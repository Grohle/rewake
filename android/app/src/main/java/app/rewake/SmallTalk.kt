package app.rewake

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Instant, natural answers for everyday conversation at the bedside ("hola", "gracias", "buenas noches",
 * "no puedo dormir", "¿cuánto me queda de dormir?"...), grounded on the clock's real state.
 * A 0.6 B on-device model is poor at small talk (it parrots and takes seconds), so these never reach it.
 */
object SmallTalk {
    data class Answer(val text: String, val chips: List<String> = emptyList())

    private fun pick(vararg o: String) = o[(System.nanoTime() % o.size).toInt().let { if (it < 0) -it else it }]

    private fun nextAlarm(): Pair<Alarm, ZonedDateTime>? = AlarmScheduler.nextOverall(Store.s.alarms)

    private fun alarmPhrase(): String? = nextAlarm()?.let { (_, t) ->
        Conversation.whenText(t.toLocalDate().toString(), "%02d:%02d".format(t.hour, t.minute))
    }

    private fun sleepLeft(): String? = nextAlarm()?.let { (_, t) ->
        val d = Duration.between(ZonedDateTime.now(), t)
        if (d.isNegative || d.toHours() > 16) return null
        val h = d.toHours(); val m = d.toMinutes() % 60
        when {
            h == 0L -> tr("$m minutes", "$m minutos")
            m < 10 -> tr("$h hour${if (h > 1) "s" else ""}", "$h hora${if (h > 1) "s" else ""}")
            m in 25..35 -> tr("$h and a half hours", "$h horas y media")
            else -> tr("$h h $m min", "$h horas y $m minutos")
        }
    }

    private fun weatherLine(): String? {
        val st = Store.s
        val w = st.primaryWeather ?: return null
        val d = w.daily.firstOrNull()
        return tr("it's ${Fmt.deg(w.temp)} and ${Wmo.text(w.code).lowercase()}", "hace ${Fmt.deg(w.temp)} y está ${Wmo.text(w.code).lowercase()}") +
            (d?.let { tr(", up to ${Fmt.deg(it.max)}", ", con máxima de ${Fmt.deg(it.max)}") } ?: "") +
            (d?.takeIf { it.pop >= 50 }?.let { tr(". Take an umbrella", ". Coge paraguas") } ?: "")
    }

    private fun firstEventToday(): String? {
        val st = Store.s
        val zone = java.time.ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val e = Agenda.items(st, LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli(), 1)
            .firstOrNull { !it.allDay && it.start > now } ?: return null
        return tr("first up: ${e.title} at ${Fmt.time(e.start, true)}", "lo primero: ${e.title} a las ${Fmt.time(e.start, true)}")
    }

    private val examples get() = listOf(tr("Set an alarm at 7", "Pon una alarma a las 7"), tr("Timer 10 minutes", "Temporizador de 10 minutos"), tr("What do I have tomorrow?", "¿Qué tengo mañana?"))

    /** Returns an answer for small talk, or null if it isn't. [raw] is the user's text. */
    fun answer(raw: String): Answer? {
        val t = " " + CommandParser.normalize(raw).trim() + " "
        fun has(re: String) = Regex(re).containsMatchIn(t)
        val hour = LocalTime.now().hour
        val words = t.trim().split(' ').size

        // sleep and alarms, grounded
        if (has("cuanto (me queda|queda) (de|para) (dormir|despertar|que suene)|cuantas horas (duermo|me quedan|puedo dormir)|how (long|much) (can i|until i|do i have to) (sleep|wake)|how many hours.*sleep")) {
            val left = sleepLeft() ?: return Answer(tr("You have no alarm in the next hours.", "No tienes ninguna alarma en las próximas horas."), listOf(tr("Set an alarm at 7", "Pon una alarma a las 7")))
            return Answer(tr("You can still sleep $left. Your alarm goes off ${alarmPhrase()}.", "Aún puedes dormir $left. Tu alarma suena ${alarmPhrase()}."))
        }
        if (has("a que hora me (levanto|despierto|despiertas|toca levantarme)|cuando (suena|me despiertas|me levanto)|what time (do i|am i) (wake|get) up|when do i wake")) {
            val a = alarmPhrase() ?: return Answer(tr("You have no alarms on. Shall I set one?", "No tienes alarmas activas. ¿Te pongo una?"), listOf(tr("Set an alarm at 7", "Pon una alarma a las 7")))
            return Answer(tr("Your next alarm is $a.", "Tu próxima alarma es $a."))
        }
        if (has("no puedo dormir|no me puedo dormir|no tengo (nada de |mucho |ni gota de )?sueno|me he desvelado|insomnio|can'?t sleep|cannot sleep|not sleepy")) {
            val left = sleepLeft()
            return Answer(pick(
                tr("Try putting the screen away and breathing slowly for a few minutes.", "Prueba a dejar las pantallas y respirar despacio unos minutos."),
                tr("Dim the lights and try counting slow breaths. It usually helps.", "Baja la luz y cuenta respiraciones lentas. Suele ayudar."),
            ) + (left?.let { tr(" You still have $left until the alarm.", " Aún te quedan $left hasta la alarma.") } ?: ""))
        }
        if (has("buenas noches|me voy a (dormir|la cama|acostar)|a dormir|good ?night|going to (bed|sleep)")) {
            val a = alarmPhrase()
            return Answer(tr("Good night! ", "¡Buenas noches! ") + (a?.let { tr("I'll wake you $it.", "Te despierto $it.") } ?: tr("You have no alarm set.", "No tienes ninguna alarma puesta.")) +
                tr(" Sleep well.", " Que descanses."), if (a == null) listOf(tr("Set an alarm at 7", "Pon una alarma a las 7")) else emptyList())
        }
        if (has("buenos dias|good morning|buen dia")) {
            val parts = listOfNotNull(weatherLine(), firstEventToday())
            return Answer(tr("Good morning! ", "¡Buenos días! ") + if (parts.isEmpty()) tr("Have a great day.", "Que tengas un buen día.") else Fmt.cap(parts.joinToString(tr("; ", "; "))) + ".")
        }
        if (has("(estoy|me siento|ando|vaya dia|que dia) .*(cansad|agotad|reventad|hecho polvo|sueno)|tengo (mucho )?sueno|i'?m (so |very |really )?(tired|exhausted|sleepy)")) {
            val a = alarmPhrase()
            return Answer(pick(tr("Then it's time to rest.", "Pues toca descansar."), tr("Long day, huh? Time to recharge.", "Vaya día, ¿eh? Toca recargar pilas.")) +
                (a?.let { tr(" Your alarm is $it.", " Tu alarma es $it.") } ?: ""),
                if (a != null) listOf(tr("Turn off the next alarm", "Desactiva la próxima alarma")) else emptyList())
        }
        // social
        if (has("^ ?(muchas )?gracias|^ ?thanks?( you)?|^ ?thank you|te lo agradezco|^ ?genial|^ ?perfecto|^ ?great|^ ?perfect") && words <= 6)
            return Answer(pick(tr("You're welcome!", "¡De nada!"), tr("Anytime.", "Para eso estoy."), tr("Happy to help.", "¡Un placer!")))
        if (has("(que tal|como estas|como andas|como te va|how are you|how'?s it going)"))
            return Answer(pick(tr("All good here, thanks! How about you?", "¡Muy bien, gracias! ¿Y tú?"), tr("Great, keeping time as usual. What can I do for you?", "Genial, aquí contando los minutos. ¿Qué necesitas?")))
        if (has("^ ?(hola|buenas|hey|ey|ola|hello|hi|hiya)\\b") && words <= 4) {
            val g = when (hour) { in 5..11 -> tr("Good morning!", "¡Buenos días!"); in 12..20 -> tr("Hi!", "¡Hola!"); else -> tr("Good evening!", "¡Buenas noches!") }
            return Answer("$g " + tr("What can I do for you?", "¿En qué te ayudo?"), examples)
        }
        if (has("(como te llamas|quien eres|que eres|tu nombre|what'?s your name|who are you|what are you)"))
            return Answer(tr("I'm Rewake, your alarm clock. I set alarms, timers and reminders, and I can tell you the weather and your agenda, all offline.",
                "Soy Rewake, tu despertador. Pongo alarmas, temporizadores y recordatorios, y te cuento el tiempo y tu agenda, todo sin conexión."), examples)
        if (has("(que (puedes|sabes) hacer|en que me (puedes )?ayudar|para que sirves|ayuda|what can you do|help me|^ ?help)"))
            return Answer(tr("I can set alarms and timers, run the stopwatch, remind you of things, add events and tell you the weather or what's on your agenda. Just ask.",
                "Puedo poner alarmas y temporizadores, usar el cronómetro, recordarte cosas, apuntar eventos y decirte el tiempo o tu agenda. Pídemelo sin más."), examples)
        if (has("(chiste|algo gracioso|hazme reir|joke|make me laugh|something funny)"))
            return Answer(if (I18n.spanish) pick(
                "¿Por qué el despertador nunca está triste? Porque siempre tiene a alguien a quien levantar el ánimo.",
                "Le dije a mi despertador que me dejara en paz. Me dio diez minutos más y luego volvió a la carga.",
                "¿Qué le dice un reloj a otro? ¡Qué hora más tarde!",
            ) else pick(
                "Why did the alarm clock go to therapy? It was too wound up.",
                "I told my alarm clock to leave me alone. It gave me ten more minutes, then came right back.",
                "What does a clock do when it's hungry? It goes back four seconds.",
            ))
        if (has("(que dia es|que fecha|en que dia estamos|what'?s the date|what day is it|today'?s date)")) {
            val d = LocalDate.now().format(DateTimeFormatter.ofPattern(if (I18n.spanish) "EEEE d 'de' MMMM" else "EEEE, MMMM d", I18n.locale))
            return Answer(tr("Today is $d.", "Hoy es $d."))
        }
        if (has("^ ?(adios|hasta luego|hasta manana|chao|bye|see you)\\b") && words <= 5)
            return Answer(pick(tr("See you!", "¡Hasta luego!"), tr("Bye! I'll be here.", "¡Adiós! Aquí estaré.")))
        if (has("^ ?(vale|ok|okay|okey|de acuerdo|entendido|got it|alright|cool)\\s*$"))
            return Answer(pick(tr("Great.", "Perfecto."), tr("OK!", "¡Hecho!")))
        if (has("(te quiero|eres (el mejor|genial|muy util)|love you|you'?re (the best|great|awesome))"))
            return Answer(pick(tr("Aw, thank you! I'll keep waking you up right on time.", "¡Qué detalle! Yo seguiré despertándote puntual.")))
        return null
    }
}
