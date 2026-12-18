#!/system/bin/sh
# Rewake boot hook, started by init (see rewake.rc) in the "su" SELinux domain.
# The real logic lives in /data/rewake/main.sh (root-only) so it can be updated without reflashing.
D=/data/rewake
mkdir -p $D && chmod 700 $D
# Make sure charging is enabled at boot (the daemon applies the limit afterwards).
echo "0 0" > /proc/mtk_battery_cmd/current_cmd 2>/dev/null
if [ -f $D/main.sh ]; then
  exec /system/bin/sh $D/main.sh
fi
# Minimal fallback if main.sh is missing: ADB firewall + Tailscale.
for ipt in iptables ip6tables; do
  $ipt -D INPUT -p tcp --dport 5555 ! -i lo -j DROP 2>/dev/null
  $ipt -I INPUT -p tcp --dport 5555 ! -i lo -j DROP
done
mkdir -p /data/tailscale && chmod 700 /data/tailscale
export HOME=/data/tailscale TS_LOGS_DIR=/data/tailscale
exec /system/bin/tailscaled --tun=userspace-networking \
  --statedir=/data/tailscale --socket=/data/tailscale/tailscaled.sock \
  --no-logs-no-support --port=41641 \
  --socks5-server=localhost:1055 --outbound-http-proxy-listen=localhost:1056
