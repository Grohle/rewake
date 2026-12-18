package app.rewake

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong

/**
 * The assistant's turn logic (shared by voice, the chat sheet, the web panel and the CLI):
 *  - resolves commands with the deterministic parser, then the local LLM, then the cloud assistant;
 *  - asks for what is missing ("¿A qué hora la pongo?") and remembers the half-built action;
 *  - asks for confirmation when the local LLM had to guess or something gets deleted ("¿Lo confirmo?");
 *  - answers with a short sentence plus widget cards (alarm, timer, stopwatch, reminder, event, weather)
 *    that stay live in the chat and can be undone.
 */
object Conversation {
    private const val TAG = "Conversation"
    data class Reply(val text: String, val ok: Boolean = true, val ask: String = "")

    private val MUTATING = setOf(
        "create_alarm", "update_alarm", "delete_alarm", "start_timer", "cancel_timer", "pause_timer", "stopwatch",
        "create_reminder", "update_reminder", "complete_reminder", "delete_reminder", "create_event", "delete_event", "configure",
    )
    private val DESTRUCTIVE = setOf("delete_alarm", "delete_reminder", "delete_event", "configure")

    /** A question waiting for an answer: "confirm" (with the actions to run) or a missing slot. */
    private data class Pending(val msgTs: Long, val ask: String, val actions: List<CommandParser.Action>, val cardIds: List<Long> = emptyList())
    @Volatile private var pending: Pending? = null
    private val ids = AtomicLong(System.currentTimeMillis())

    fun hasPending() = pending != null

    private val yes = Regex("^(?:si|sip|vale|ok|okay|okey|confirma|confirmar|confirmo|adelante|hazlo|claro|de acuerdo|perfecto|correcto|eso es|venga|yes|yeah|yep|sure|confirm|do it|go ahead|please do|sounds good)\\b")
    private val no = Regex("^(?:no|nop|cancela|cancelar|cancelalo|dejalo|olvidalo|nada|da igual|mejor no|para|cancel|nope|never ?mind|forget it|stop)\\b")

    /** Handles one user turn. [via] is "voice" or "text". Adds the user and assistant messages to the chat. */
    @Synchronized
    fun handle(ctx: Context, text: String, via: String): Reply {
        Store.addChat(ChatMsg("user", text.trim(), via = via))
        val ts = System.currentTimeMillis() + 1
        val out = try { process(ctx, text.trim(), ts) } catch (e: Exception) {
            Log.w(TAG, "handle", e)
            Out(tr("Something went wrong: ", "Algo ha fallado: ") + (e.message ?: e.javaClass.simpleName), ok = false)
        }
        if (out.cloud) return Reply(Store.s.chat.lastOrNull()?.takeIf { it.role != "user" }?.text ?: out.text, out.ok)
        Store.addChat(ChatMsg("assistant", out.text, ts, out.cards, via, out.ask, out.chips))
        // suggestions only re-open the mic when the reply is a question ("¿En qué te ayudo?")
        val listen = if (out.ask == "suggest") (if (out.text.trim().endsWith("?")) "suggest" else "") else out.ask
        return Reply(out.text, out.ok, listen)
    }

    private data class Out(
        val text: String, val cards: List<Card> = emptyList(), val ask: String = "", val chips: List<String> = emptyList(),
        val ok: Boolean = true, val cloud: Boolean = false,
    )

    private fun process(ctx: Context, text: String, ts: Long): Out {
        val norm = CommandParser.normalize(text).trim()
        // ---- answer to a pending question
        pending?.let { p ->
            pending = null
            Store.closeAsk(p.msgTs)
            if (p.ask == "confirm") {
                if (yes.containsMatchIn(norm)) return runConfirmed(ctx, p)
                p.cardIds.forEach { id -> Store.updateCard(id) { it.copy(status = "cancelled") } }
                // a correction of the single pending action ("no, at 8" / "better 10 minutes"): apply it, no new question
                correction(p, text, norm)?.let { return execute(ctx, listOf(it to false), emptyList(), emptyList(), ts) }
                if (no.containsMatchIn(norm)) return Out(tr("OK, I won't.", "Vale, no lo hago."))
                // anything else: a new request
            } else {
                if (no.containsMatchIn(norm) && norm.split(' ').size <= 3) return Out(tr("OK, cancelled.", "Vale, lo dejo."))
                fill(p, text, norm)?.let { return execute(ctx, listOf(it to false), emptyList(), emptyList(), ts) }
            }
        }
        // ---- "what do I have tomorrow?" → instant answer with the day's cards
        CommandParser.agendaDay(text)?.let { return agenda(it) }
        // ---- new request
        val clauses = CommandParser.split(text).let { if (it.size <= 1) listOf(text) else it }
        val actions = ArrayList<Pair<CommandParser.Action, Boolean>>() // (action, guessed by the LLM)
        val answers = ArrayList<String>()
        val widgets = ArrayList<String>()
        val unresolved = ArrayList<String>()
        for (c in clauses) {
            val r = CommandParser.parse(c)
            when {
                r == null -> unresolved += c
                r.ask != null && clauses.size == 1 -> {
                    pending = Pending(ts, r.ask, r.actions)
                    return Out(r.reply ?: "?", ask = r.ask, chips = slotChips(r.ask))
                }
                r.ask != null -> unresolved += c // incomplete part of a compound request: let the model try it
                else -> { actions += r.actions.map { it to false }; r.reply?.let(answers::add); r.widget?.let(widgets::add) }
            }
        }
        // Only real requests go to the action model; everything else is conversation (never invent tasks).
        val requests = unresolved.filter { CommandParser.isRequest(it) }
        var chatty = unresolved.size > requests.size
        if (requests.isNotEmpty()) {
            if (LocalLlm.available(ctx)) {
                for (c in requests) {
                    val got = runCatching { CommandParser.repair(c, LocalLlm.run(ctx, CommandParser.canonicalize(c), CommandParser.classify(c))) }
                        .onFailure { Log.w(TAG, "llm", it) }.getOrDefault(emptyList())
                    if (got.isEmpty()) { chatty = true; continue }
                    // the model could not know a missing value: ask for it instead of guessing
                    got.firstOrNull { it.args.has("_ask") }?.let { half ->
                        if (actions.isEmpty() && requests.size == 1) {
                            val ask = half.args.getString("_ask")
                            val clean = CommandParser.Action(half.tool, JSONObject(half.args.toString()).apply { remove("_ask") })
                            pending = Pending(ts, ask, listOf(clean))
                            val w = whenText(clean.args.optString("date"), "").ifBlank { Fmt.repeat(daysOf(clean.args)) }
                            return Out(if (w.isBlank()) tr("What time should I wake you?", "¿A qué hora te despierto?")
                                else tr("What time should I wake you $w?", "¿A qué hora te despierto $w?"), ask = ask, chips = slotChips(ask))
                        }
                    }
                    actions += got.filter { !it.args.has("_ask") }.map { it to true }
                }
            } else if (cloudReady()) return cloud(ctx, text)
            else chatty = true
        }
        if (actions.isEmpty() && answers.isEmpty()) return talk(ctx, text)
        if (chatty && actions.isEmpty()) return talk(ctx, text)
        return execute(ctx, actions, answers, widgets, ts)
    }

    // ------------------------------------------------------------------ slots

    private fun slotChips(ask: String) = when (ask) {
        "alarm_time" -> listOf("07:00", "07:30", "08:00")
        "timer_duration" -> listOf("5 min", "10 min", "15 min", "30 min")
        else -> emptyList()
    }

    private fun correction(p: Pending, raw: String, norm: String): CommandParser.Action? {
        val a = p.actions.singleOrNull() ?: return null
        // a full new command is not a correction
        if (CommandParser.parse(raw)?.actions?.isNotEmpty() == true) return null
        val slot = when (a.tool) {
            "create_alarm" -> "alarm_time".takeIf { CommandParser.clockTime(norm) != null }
            "start_timer" -> "timer_duration".takeIf { CommandParser.duration(norm) != null }
            "create_reminder" -> if (CommandParser.clockTime(norm) != null) "reminder_time" else null
            else -> null
        } ?: return null
        if (slot == "reminder_time") {
            val t = CommandParser.clockTime(norm)!!
            val args = JSONObject(a.args.toString()).put("time", "%02d:%02d".format(t.hour, t.minute))
            CommandParser.date(norm)?.let { args.put("date", it.toString()) }
            return CommandParser.Action(a.tool, args)
        }
        return fill(p.copy(ask = slot), raw, norm)
    }

    private fun fill(p: Pending, raw: String, norm: String): CommandParser.Action? {
        val base = p.actions.firstOrNull() ?: return null
        val args = JSONObject(base.args.toString())
        when (p.ask) {
            "alarm_time" -> {
                val t = CommandParser.clockTime(norm) ?: CommandParser.clockTime("a las $norm") ?: return null
                args.put("time", "%02d:%02d".format(t.hour, t.minute))
            }
            "timer_duration" -> {
                val d = CommandParser.duration(norm) ?: norm.split(' ').firstOrNull()?.toIntOrNull()?.let { it * 60_000L }
                    ?: CommandParser.duration("$norm minutos") ?: return null
                args.put("seconds", d / 1000)
            }
            "reminder_title" -> {
                // the answer may carry its own time/date: reuse the full reminder parser
                CommandParser.parse("recuerdame $raw")?.actions?.firstOrNull { it.tool == "create_reminder" }?.let { return it }
                args.put("title", raw.trim().trimEnd('.', '!', '?').replaceFirstChar { it.uppercase() })
            }
            else -> return null
        }
        return CommandParser.Action(base.tool, args)
    }

    // ------------------------------------------------------------------ execution

    private fun needsConfirm(actions: List<Pair<CommandParser.Action, Boolean>>): Boolean {
        val mut = actions.filter { it.first.tool in MUTATING }
        if (mut.isEmpty()) return false
        return when (Store.s.settings.confirm) {
            "never" -> false
            "always" -> true
            else -> mut.any { it.second || it.first.tool in DESTRUCTIVE } || mut.count { it.first.tool == "update_alarm" } > 1
        }
    }

    private fun execute(ctx: Context, actions: List<Pair<CommandParser.Action, Boolean>>, answers: List<String>, widgets: List<String>, ts: Long): Out {
        val wcards = widgets.map { w -> Card(ids.incrementAndGet(), "weather", "", if (w == "weather_tomorrow") "tomorrow" else "now") }
        if (needsConfirm(actions)) {
            val list = actions.map { it.first }
            val cards = list.map { preview(it).copy(status = "pending", tool = it.tool, args = it.args.toString()) }
            pending = Pending(ts, "confirm", list, cards.map { it.id })
            val q = if (list.size == 1) question(list[0]) else tr("Shall I do these ${list.size} things?", "¿Hago estas ${list.size} cosas?")
            return Out(q, cards + wcards, "confirm", listOf(tr("Confirm", "Confirmar"), tr("Cancel", "Cancelar")))
        }
        val cards = ArrayList<Card>()
        val lines = ArrayList<String>(answers)
        var ok = true
        actions.forEach { (a, _) ->
            val before = snapshot(a)
            val res = Tools.call(ctx, a.tool, a.args)
            val o = runCatching { JSONObject(res) }.getOrNull()
            if (o?.has("error") == true) { ok = false; lines += "⚠️ " + o.getString("error"); return@forEach }
            cardFor(a.tool, a.args, o, before)?.let(cards::add)
            lines += phrase(a, o, before)
        }
        Haptics.heavy()
        return Out(lines.filter { it.isNotBlank() }.joinToString("\n").ifBlank { tr("Done.", "Hecho.") }, cards + wcards, ok = ok)
    }

    private fun runConfirmed(ctx: Context, p: Pending): Out {
        val lines = ArrayList<String>()
        p.actions.forEachIndexed { i, a ->
            val before = snapshot(a)
            val res = Tools.call(ctx, a.tool, a.args)
            val o = runCatching { JSONObject(res) }.getOrNull()
            val cardId = p.cardIds.getOrNull(i)
            if (o?.has("error") == true) {
                lines += "⚠️ " + o.getString("error")
                cardId?.let { id -> Store.updateCard(id) { it.copy(status = "failed") } }
            } else {
                val done = cardFor(a.tool, a.args, o, before)
                cardId?.let { id -> Store.updateCard(id) { c -> (done ?: c).copy(id = c.id, status = "done") } }
                lines += phrase(a, o, before)
            }
        }
        Haptics.heavy()
        return Out(lines.joinToString("\n").ifBlank { tr("Done.", "Hecho.") })
    }

    /** Called from a card's "Confirm" / "Cancel" chip without voice. */
    fun undo(ctx: Context, card: Card) {
        if (card.undoTool.isBlank() || card.status != "done") return
        Thread {
            Tools.call(ctx, card.undoTool, runCatching { JSONObject(card.undoArgs) }.getOrDefault(JSONObject()))
            Store.updateCard(card.id) { it.copy(status = "undone") }
            Haptics.click()
        }.start()
    }

    // ------------------------------------------------------------------ cloud

    private fun cloudReady(): Boolean {
        val s = Store.s.settings
        return when (s.aiProvider) { "bridge" -> s.aiBridge.isNotBlank(); "openai" -> s.aiBase.isNotBlank() || s.aiKey.isNotBlank(); else -> s.aiKey.isNotBlank() }
    }

    private fun cloud(ctx: Context, text: String): Out {
        Assistant.ask(ctx, text, addUser = false)
        return Out("", cloud = true)
    }

    // ------------------------------------------------------------------ conversation

    /** Conversation: instant grounded small talk first, then the cloud assistant, then the local model. */
    private fun talk(ctx: Context, text: String): Out {
        SmallTalk.answer(text)?.let { a -> return Out(a.text, ask = if (a.chips.isNotEmpty()) "suggest" else "", chips = a.chips) }
        return chat(ctx, text)
    }

    /** Plain conversation: cloud assistant if configured, else a short local answer grounded on the clock's state. */
    private fun chat(ctx: Context, text: String): Out {
        if (cloudReady()) return cloud(ctx, text)
        if (!LocalLlm.available(ctx)) return Out(tr("Sorry, I didn't get that. Try “set an alarm at 7” or “remind me…”.",
            "Perdona, no te he entendido. Prueba con «pon una alarma a las 7» o «recuérdame…»."), ok = false)
        val reply = runCatching { LocalLlm.chat(ctx, text, facts()) }.onFailure { Log.w(TAG, "chat", it) }.getOrDefault("")
        return if (reply.isBlank()) Out(tr("Sorry, I didn't get that.", "Perdona, no te he entendido."), ok = false) else Out(reply)
    }

    /** What the local model may talk about (kept short: it is evaluated on every chat request). */
    fun facts(): String {
        val st = Store.s
        val now = java.time.ZonedDateTime.now()
        val today = LocalDate.now()
        val b = StringBuilder()
        b.append("- Next alarm: ").append(AlarmScheduler.nextOverall(st.alarms)?.let {
            "${it.first.label}, " + whenText(it.second.toLocalDate().toString(), "%02d:%02d".format(it.second.hour, it.second.minute))
        } ?: "none").append('\n')
        st.primaryWeather?.let { w ->
            b.append("- Weather in ${st.settings.primary.name}: ${Fmt.deg(w.temp)}, ${Wmo.text(w.code)}")
            w.daily.firstOrNull()?.let { d -> b.append(", today ${Fmt.deg(d.min)}–${Fmt.deg(d.max)}, rain ${d.pop}%") }
            w.daily.getOrNull(1)?.let { d -> b.append("; tomorrow ${Wmo.text(d.code)} ${Fmt.deg(d.min)}–${Fmt.deg(d.max)}, rain ${d.pop}%") }
            b.append('\n')
        }
        val zone = java.time.ZoneId.systemDefault()
        val ev = Agenda.items(st, today.atStartOfDay(zone).toInstant().toEpochMilli(), 2).take(6)
        if (ev.isNotEmpty()) b.append("- Agenda: ").append(ev.joinToString("; ") { "${Fmt.dayLabel(Fmt.localDate(it.start))} ${Fmt.eventWhen(it, true)} ${it.title}" }).append('\n')
        val rem = st.tasks.filter { !it.done }.take(6)
        if (rem.isNotEmpty()) b.append("- Reminders: ").append(rem.joinToString("; ") { it.title + (whenText(it.dueDate, it.dueTime).takeIf { w -> w.isNotBlank() }?.let { w -> " ($w)" } ?: "") }).append('\n')
        if (st.timers.isNotEmpty()) b.append("- Timers: ").append(st.timers.joinToString("; ") { it.label.ifBlank { "timer" } + " until " + Fmt.time(it.endAt, true) }).append('\n')
        // the clock goes last: everything above stays in the model's prompt cache between requests
        b.append("- Now: ").append(now.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", I18n.locale))).append('\n')
        return b.toString()
    }

    /** The day's events and reminders as cards, with a one-line spoken summary. */
    private fun agenda(day: LocalDate): Out {
        val st = Store.s
        val zone = java.time.ZoneId.systemDefault()
        val days = (java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), day) + 1).toInt().coerceIn(1, 14)
        val ev = Agenda.items(st, day.atStartOfDay(zone).toInstant().toEpochMilli(), days).filter { Fmt.localDate(it.start) == day }
        val rem = st.tasks.filter { !it.done && (it.dueDate == day.toString() || (day == LocalDate.now() && it.dueDate.isBlank())) }
        val label = whenText(day.toString(), "")
        val cards = ev.take(6).map { e ->
            Card(ids.incrementAndGet(), "event", e.title, Fmt.eventWhen(e, st.settings.use24h),
                args = JSONObject().put("date", day.toString()).put("location", e.location).toString())
        } + rem.take(6).map { t -> Card(ids.incrementAndGet(), "reminder", t.title, whenText(t.dueDate, t.dueTime), ref = t.id) }
        if (cards.isEmpty()) return Out(tr("Nothing on your agenda $label.", "No tienes nada en la agenda $label.").replace("  ", " "))
        val parts = ArrayList<String>()
        if (ev.isNotEmpty()) parts += tr("${ev.size} event${if (ev.size > 1) "s" else ""}", "${ev.size} evento${if (ev.size > 1) "s" else ""}")
        if (rem.isNotEmpty()) parts += tr("${rem.size} reminder${if (rem.size > 1) "s" else ""}", "${rem.size} recordatorio${if (rem.size > 1) "s" else ""}")
        val first = ev.firstOrNull()?.let { e -> if (e.allDay) e.title else tr("first: ${e.title} at ${Fmt.time(e.start, true)}", "lo primero: ${e.title} a las ${Fmt.time(e.start, true)}") }
        val head = Fmt.cap(label.ifBlank { tr("that day", "ese día") })
        return Out(tr("$head you have ", "$head tienes ") + parts.joinToString(tr(" and ", " y ")) + (first?.let { ", $it" } ?: "") + ".", cards)
    }

    // ------------------------------------------------------------------ cards & phrases

    private fun alarmOf(id: Long) = Store.s.alarms.find { it.id == id }

    /** State needed to describe an action that removes or changes something. */
    private fun snapshot(a: CommandParser.Action): Any? = when (a.tool) {
        "update_alarm", "delete_alarm" -> alarmOf(a.args.optLong("id"))
        "delete_reminder", "complete_reminder", "update_reminder" -> Store.s.tasks.find { it.id == a.args.optLong("id") }
        "delete_event" -> Store.s.events.find { it.id == a.args.optLong("id") }
        else -> null
    }

    private fun hhmm(h: Int, m: Int) = "%02d:%02d".format(h, m)

    /** "hoy a las 07:00", "mañana", "el lunes a las 10:00", "el sáb 3 ene" (lower case, ready for a sentence). */
    fun whenText(date: String, time: String): String {
        val d = runCatching { LocalDate.parse(date.take(10)) }.getOrNull()
        val today = LocalDate.now()
        val day = when {
            d == null -> ""
            d == today -> tr("today", "hoy")
            d == today.plusDays(1) -> tr("tomorrow", "mañana")
            d.isAfter(today) && d.isBefore(today.plusDays(7)) ->
                tr("on ", "el ") + d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE", I18n.locale)).let { if (I18n.spanish) it else Fmt.cap(it) }
            else -> tr("on ", "el ") + d.format(java.time.format.DateTimeFormatter.ofPattern(if (I18n.spanish) "EEE d MMM" else "EEE, MMM d", I18n.locale)).replace(".", "")
        }
        val at = if (time.isNotBlank()) tr("at ", "a las ") + time.take(5) else ""
        return listOf(day, at).filter { it.isNotBlank() }.joinToString(" ")
    }

    private fun daysOf(args: JSONObject): Int {
        val v = args.opt("days") ?: return 0
        val list = when (v) { is JSONArray -> (0 until v.length()).map { v.getString(it) }; is String -> v.split(',', ' '); else -> emptyList() }
        var mask = 0
        list.map { it.trim().lowercase() }.forEach { d ->
            when (d) {
                "weekdays" -> mask = mask or 0b0011111; "weekends" -> mask = mask or 0b1100000; "daily", "everyday" -> mask = 0b1111111
                else -> listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun").indexOf(d.take(3)).takeIf { it >= 0 }?.let { mask = mask or (1 shl it) }
            }
        }
        return mask
    }

    private fun alarmSub(label: String, days: Int, date: String): String {
        val r = Fmt.repeat(days).ifEmpty { if (date.isNotBlank()) whenText(date, "") else tr("once", "una vez") }
        return listOf(label, r).filter { it.isNotBlank() }.joinToString(" · ")
    }

    /** Card for an action that has not run yet (confirmation). */
    private fun preview(a: CommandParser.Action): Card {
        val g = a.args
        val id = ids.incrementAndGet()
        return when (a.tool) {
            "create_alarm" -> Card(id, "alarm", g.optString("time"), alarmSub(g.optString("label").ifBlank { tr("Alarm", "Alarma") }, daysOf(g), g.optString("date")))
            "update_alarm", "delete_alarm" -> alarmOf(g.optLong("id"))?.let { al ->
                Card(id, "alarm", hhmm(al.hour, al.minute), al.label + " · " + when {
                    a.tool == "delete_alarm" -> tr("will be deleted", "se eliminará")
                    g.has("enabled") && !g.optBoolean("enabled") -> tr("will be turned off", "se desactivará")
                    else -> tr("will be updated", "se actualizará")
                }, ref = al.id)
            } ?: Card(id, "info", tr("Alarm", "Alarma"))
            "start_timer" -> Card(id, "timer", Fmt.duration(timerMs(g)), g.optString("label"))
            "cancel_timer" -> Card(id, "info", tr("Cancel timer", "Cancelar temporizador"))
            "stopwatch" -> Card(id, "stopwatch", swTitle(g.optString("action")))
            "create_reminder" -> Card(id, "reminder", g.optString("title"), whenText(g.optString("date"), g.optString("time")))
            "delete_reminder", "complete_reminder", "update_reminder" -> Card(id, "reminder",
                Store.s.tasks.find { it.id == g.optLong("id") }?.title ?: tr("Reminder", "Recordatorio"),
                if (a.tool == "delete_reminder") tr("will be deleted", "se eliminará") else "")
            "create_event" -> Card(id, "event", g.optString("title"), whenText(g.optString("date"), g.optString("start")), args = g.toString())
            else -> Card(id, "info", a.tool.replace('_', ' '))
        }
    }

    private fun timerMs(g: JSONObject) = (g.optLong("hours") * 3600 + g.optLong("minutes") * 60 + g.optLong("seconds")) * 1000

    private fun swTitle(action: String) = when (action) {
        "stop" -> tr("Stopwatch stopped", "Cronómetro parado"); "reset" -> tr("Stopwatch reset", "Cronómetro a cero")
        "lap" -> tr("Lap", "Vuelta"); else -> tr("Stopwatch", "Cronómetro")
    }

    /** Card for something that just ran (built from the tool's output). Public: the cloud assistant uses it too. */
    fun cardFor(tool: String, g: JSONObject, o: JSONObject?, before: Any? = null): Card? {
        val id = ids.incrementAndGet()
        return when (tool) {
            "create_alarm" -> {
                val al = alarmOf(o?.optLong("id") ?: 0) ?: return null
                Card(id, "alarm", hhmm(al.hour, al.minute), alarmSub(al.label, al.days, al.date), ref = al.id,
                    undoTool = "delete_alarm", undoArgs = JSONObject().put("id", al.id).toString())
            }
            "update_alarm" -> {
                val al = alarmOf(g.optLong("id")) ?: return null
                val prev = before as? Alarm
                Card(id, "alarm", hhmm(al.hour, al.minute), alarmSub(al.label, al.days, al.date), ref = al.id,
                    undoTool = if (prev != null) "update_alarm" else "",
                    undoArgs = prev?.let { JSONObject().put("id", it.id).put("enabled", it.enabled).put("time", hhmm(it.hour, it.minute)).toString() } ?: "")
            }
            "delete_alarm" -> (before as? Alarm)?.let { Card(id, "info", "${hhmm(it.hour, it.minute)} · ${it.label}", tr("Alarm deleted", "Alarma eliminada")) }
            "start_timer" -> {
                val tid = o?.optLong("id") ?: return null
                Card(id, "timer", Fmt.duration(timerMs(g)), o.optString("label"), ref = tid,
                    undoTool = "cancel_timer", undoArgs = JSONObject().put("id", tid).toString())
            }
            "cancel_timer" -> Card(id, "info", tr("Timer cancelled", "Temporizador cancelado"))
            "pause_timer" -> Card(id, "timer", tr("Timer", "Temporizador"), ref = g.optLong("id"))
            "stopwatch" -> Card(id, "stopwatch", swTitle(g.optString("action")))
            "create_reminder" -> {
                val tid = o?.optLong("id") ?: return null
                val t = Store.s.tasks.find { it.id == tid }
                Card(id, "reminder", t?.title ?: g.optString("title"), whenText(o.optString("date"), o.optString("time")), ref = tid,
                    undoTool = "delete_reminder", undoArgs = JSONObject().put("id", tid).toString())
            }
            "update_reminder", "complete_reminder" -> Store.s.tasks.find { it.id == g.optLong("id") }?.let {
                Card(id, "reminder", it.title, whenText(it.dueDate, it.dueTime), ref = it.id)
            }
            "delete_reminder" -> (before as? Task)?.let { Card(id, "info", it.title, tr("Reminder deleted", "Recordatorio eliminado")) }
            "create_event" -> {
                val eid = o?.optLong("id") ?: return null
                Card(id, "event", g.optString("title"), whenText(g.optString("date"), g.optString("start")) +
                    (g.optString("end").takeIf { it.isNotBlank() }?.let { "–$it" } ?: ""), ref = eid, args = g.toString(),
                    undoTool = "delete_event", undoArgs = JSONObject().put("id", eid).toString())
            }
            "delete_event" -> (before as? Event)?.let { Card(id, "info", it.title, tr("Event deleted", "Evento eliminado")) }
            "get_weather" -> Card(id, "weather", "", "now")
            else -> null
        }
    }

    private fun question(a: CommandParser.Action): String {
        val g = a.args
        return when (a.tool) {
            "create_alarm" -> {
                val r = Fmt.repeat(daysOf(g)).ifEmpty { whenText(g.optString("date"), "") }
                tr("Set an alarm at ${g.optString("time")}${if (r.isNotBlank()) ", $r" else ""}?", "¿Pongo una alarma a las ${g.optString("time")}${if (r.isNotBlank()) ", $r" else ""}?")
            }
            "delete_alarm" -> alarmOf(g.optLong("id"))?.let { tr("Delete the ${hhmm(it.hour, it.minute)} alarm?", "¿Elimino la alarma de las ${hhmm(it.hour, it.minute)}?") } ?: tr("Delete it?", "¿La elimino?")
            "update_alarm" -> alarmOf(g.optLong("id"))?.let {
                if (g.has("enabled") && !g.optBoolean("enabled")) tr("Turn off the ${hhmm(it.hour, it.minute)} alarm?", "¿Desactivo la alarma de las ${hhmm(it.hour, it.minute)}?")
                else tr("Change the ${hhmm(it.hour, it.minute)} alarm?", "¿Cambio la alarma de las ${hhmm(it.hour, it.minute)}?")
            } ?: tr("Change it?", "¿La cambio?")
            "start_timer" -> tr("Start a ${Fmt.duration(timerMs(g))} timer?", "¿Pongo un temporizador de ${Fmt.duration(timerMs(g))}?")
            "create_reminder" -> {
                val w = whenText(g.optString("date"), g.optString("time"))
                tr("Remind you to “${g.optString("title")}”${if (w.isNotBlank()) " $w" else ""}?", "¿Te recuerdo «${g.optString("title")}»${if (w.isNotBlank()) " $w" else ""}?")
            }
            "create_event" -> tr("Add “${g.optString("title")}” to your agenda?", "¿Añado «${g.optString("title")}» a tu agenda?")
            "delete_reminder" -> tr("Delete that reminder?", "¿Elimino ese recordatorio?")
            else -> tr("Shall I do it?", "¿Lo hago?")
        }
    }

    private fun phrase(a: CommandParser.Action, o: JSONObject?, before: Any?): String {
        val g = a.args
        return when (a.tool) {
            "create_alarm" -> {
                val al = alarmOf(o?.optLong("id") ?: 0)
                val r = al?.let { Fmt.repeat(it.days).ifEmpty { whenText(it.date, "") } } ?: ""
                tr("Alarm set for ${o?.optString("time")}${if (r.isNotBlank()) ", $r" else ""}.", "Alarma puesta a las ${o?.optString("time")}${if (r.isNotBlank()) ", $r" else ""}.")
            }
            "update_alarm" -> alarmOf(g.optLong("id"))?.let {
                if (!it.enabled) tr("The ${hhmm(it.hour, it.minute)} alarm is off.", "Alarma de las ${hhmm(it.hour, it.minute)} desactivada.")
                else tr("Alarm updated: ${hhmm(it.hour, it.minute)}.", "Alarma actualizada: ${hhmm(it.hour, it.minute)}.")
            } ?: ""
            "delete_alarm" -> (before as? Alarm)?.let { tr("The ${hhmm(it.hour, it.minute)} alarm is deleted.", "Alarma de las ${hhmm(it.hour, it.minute)} eliminada.") } ?: tr("Alarm deleted.", "Alarma eliminada.")
            "start_timer" -> tr("${Fmt.duration(timerMs(g))} timer started.", "Temporizador de ${Fmt.duration(timerMs(g))} en marcha.")
            "cancel_timer" -> tr("Timer cancelled.", "Temporizador cancelado.")
            "pause_timer" -> if (g.optBoolean("resume")) tr("Timer resumed.", "Temporizador reanudado.") else tr("Timer paused.", "Temporizador en pausa.")
            "stopwatch" -> when (g.optString("action")) {
                "stop" -> tr("Stopwatch stopped at ", "Cronómetro parado en ") + o?.optString("elapsed") + "."
                "reset" -> tr("Stopwatch reset.", "Cronómetro a cero.")
                "lap" -> tr("Lap ", "Vuelta ") + o?.optInt("laps") + "."
                else -> tr("Stopwatch running.", "Cronómetro en marcha.")
            }
            "create_reminder" -> {
                val w = whenText(o?.optString("date") ?: "", o?.optString("time") ?: "")
                if (w.isBlank()) tr("Noted: ${g.optString("title")}.", "Apuntado: ${g.optString("title")}.")
                else tr("I'll remind you $w.", "Te lo recordaré $w.")
            }
            "update_reminder" -> tr("Reminder updated.", "Recordatorio actualizado.")
            "complete_reminder" -> tr("Marked as done.", "Marcado como hecho.")
            "delete_reminder" -> tr("Reminder deleted.", "Recordatorio eliminado.")
            "create_event" -> tr("Added to your agenda.", "Añadido a tu agenda.")
            "delete_event" -> tr("Event deleted.", "Evento eliminado.")
            "snooze_alarm" -> tr("Snoozed.", "Pospuesta.")
            "stop_alarm" -> tr("Alarm off. Good morning!", "Alarma apagada. ¡Buenos días!")
            "configure" -> tr("Settings updated.", "Ajustes actualizados.")
            else -> ""
        }
    }
}
