#!/system/bin/sh
# ==========================================================================
#  Rewake - root daemon
#  Started by init (rewake.rc -> /system/bin/rewake-boot.sh -> this file).
#  Lives in /data/rewake/main.sh so it can be updated without reflashing.
#
#  - Tailscale (userspace networking, logs disabled) with auto-restart
#  - Battery charge limit (MediaTek current_cmd: stops charging WITHOUT Hi-Z,
#    the tablet keeps running from the charger)
#  - System time zone
#  - RTC alarm to power the device on if it is off
#  - Double-tap to wake (Himax touch panel SMWP node)
#  - Watchdog: keeps the Rewake app alive
#
#  Config: /data/data/app.rewake/files/root.conf (key=value, written by the app)
#  Status: <this dir>/status   Log: <this dir>/log.txt
# ==========================================================================
D=${0%/*}
APP=app.rewake
CONF=/data/data/$APP/files/root.conf
B=/sys/class/power_supply/battery
CMD=/proc/mtk_battery_cmd/current_cmd
RTC=/sys/class/rtc/rtc0/wakealarm
SMWP=/proc/touchscreen/SMWP
LOG=$D/log.txt
TS_STATE=/data/tailscale

log() { echo "$(date '+%F %T') $*" >> $LOG; }
get() { [ -f $CONF ] && grep "^$1=" $CONF | tail -1 | cut -d= -f2-; }

# rotate log
[ -f $LOG ] && [ $(wc -c < $LOG) -gt 200000 ] && mv $LOG $LOG.1
log "start"

# ---- Firewall: network ADB only from loopback (Tailscale userspace traffic arrives on lo)
for ipt in iptables ip6tables; do
  $ipt -D INPUT -p tcp --dport 5555 ! -i lo -j DROP 2>/dev/null
  $ipt -I INPUT -p tcp --dport 5555 ! -i lo -j DROP
done

# ---- Tailscale with auto-restart.
#      HOME/TS_LOGS_DIR are required: under init there is no HOME and tailscaled
#      panics with "no safe place found to store log state".
mkdir -p $TS_STATE && chmod 700 $TS_STATE
export HOME=$TS_STATE TS_LOGS_DIR=$TS_STATE
(
  while true; do
    /system/bin/tailscaled --tun=userspace-networking \
      --statedir=$TS_STATE --socket=$TS_STATE/tailscaled.sock \
      --no-logs-no-support --port=41641 \
      --socks5-server=localhost:1055 --outbound-http-proxy-listen=localhost:1056 \
      >> $D/tailscaled.log 2>&1
    log "tailscaled exited ($?), restarting in 5 s"
    [ $(wc -c < $D/tailscaled.log) -gt 500000 ] && mv $D/tailscaled.log $D/tailscaled.log.1
    sleep 5
  done
) &

# ---- Lenovo's own "battery maintain" off: we manage the limit ourselves.
#      WARNING: never `cat` StopCharging_Test / StartCharging_Test in $B: reading them ACTS.
[ -f $B/battery_maintain ] && echo 0 > $B/battery_maintain 2>/dev/null

charging=1
last_tz=""; last_rtc=""; last_dt2w=""; n=0
while true; do
  # --- Charge limit (3-point hysteresis)
  if [ -w $CMD ]; then
    lim=$(get charge_limit); case "$lim" in ''|*[!0-9]*) lim=100;; esac
    cap=$(cat $B/capacity 2>/dev/null); case "$cap" in ''|*[!0-9]*) cap=50;; esac
    if [ "$lim" -ge 100 ]; then want=1
    elif [ "$cap" -ge "$lim" ]; then want=0
    elif [ "$cap" -le $((lim - 3)) ]; then want=1
    else want=$charging
    fi
    if [ "$want" != "$charging" ] || [ $((n % 12)) -eq 0 ]; then
      if [ "$want" = 1 ]; then echo "0 0" > $CMD; else echo "0 1" > $CMD; fi
      [ "$want" != "$charging" ] && log "charging -> $want (battery $cap%, limit $lim%)"
      charging=$want
    fi
  fi

  # --- Time zone
  tz=$(get timezone)
  if [ -n "$tz" ] && [ "$tz" != "$last_tz" ]; then
    if [ "$tz" != "$(getprop persist.sys.timezone)" ]; then
      settings put global auto_time_zone 0
      service call alarm 3 s16 "$tz" > /dev/null && log "time zone -> $tz"
    fi
    last_tz=$tz
  fi

  # --- RTC wake alarm (power on from off), epoch seconds
  rtc=$(get rtc_wake); case "$rtc" in *[!0-9]*) rtc="";; esac
  if [ "$rtc" != "$last_rtc" ]; then
    echo 0 > $RTC 2>/dev/null
    now=$(date +%s)
    if [ -n "$rtc" ] && [ "$rtc" -gt $((now + 60)) ]; then
      echo "$rtc" > $RTC && log "RTC wake -> $(date -d @$rtc '+%F %T' 2>/dev/null || echo $rtc)"
    fi
    last_rtc=$rtc
  fi

  # --- Double-tap to wake
  dt2w=$(get dt2w); [ -z "$dt2w" ] && dt2w=1
  if [ "$dt2w" != "$last_dt2w" ] && [ -e $SMWP ]; then
    echo "$dt2w" > $SMWP 2>/dev/null && log "SMWP -> $dt2w"
    last_dt2w=$dt2w
  fi

  # --- Tailscale address for the app (QR codes in Settings), every ~60 s.
  #     The app can't see it itself: userspace tailscaled has no tun interface.
  if [ $((n % 12)) -eq 1 ] && [ -d /data/data/$APP/files ]; then
    TS="/system/bin/tailscale --socket=$TS_STATE/tailscaled.sock"
    ts_ip=$($TS ip -4 2>/dev/null | head -1)
    ts_name=$($TS status --json --peers=false 2>/dev/null | grep -m1 '"DNSName"' | sed 's/.*"DNSName": *"\([^"]*\)".*/\1/')
    f=/data/data/$APP/files/ts.conf
    printf 'ip=%s\nname=%s\n' "$ts_ip" "$ts_name" > $f.tmp
    owner=$(stat -c %u /data/data/$APP)
    chown $owner:$owner $f.tmp; chmod 644 $f.tmp
    chcon "$(ls -Zd /data/data/$APP/files | awk '{print $1}')" $f.tmp 2>/dev/null
    mv $f.tmp $f
  fi

  # --- App watchdog (~every 30 s)
  if [ $((n % 6)) -eq 0 ] && [ "$(get watchdog)" != "0" ]; then
    if ! pidof $APP > /dev/null; then
      log "app not running: relaunching"
      am start-foreground-service -n $APP/.RemoteService > /dev/null 2>&1
      am start -n $APP/.MainActivity > /dev/null 2>&1
    fi
  fi

  # --- Status (readable by root / adb)
  echo "battery=$cap limit=$lim charging=$charging tz=$(getprop persist.sys.timezone) rtc=$(cat $RTC 2>/dev/null) tailscaled=$(pidof tailscaled)" > $D/status

  n=$((n + 1))
  sleep 5
done
