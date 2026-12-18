#!/system/bin/sh
# Rewake - runs ON THE DEVICE as root (called by 03-build-system-image.sh).
# Turns a GSI system image into the Rewake system image:
#   - removes ext4 "shared_blocks" (read-only dedup) and grows the filesystem
#   - adds tailscaled/tailscale, the boot hook, the init service, hosts, resolv.conf
#   - appends the SELinux rule that lets init start the service as root
set -e
W=/data/local/tmp/rewake
IMG=$W/sys.img
cd $W

echo "[device] growing the image and unsharing blocks"
# Order matters: grow first (unsharing needs free space), then remove shared_blocks.
truncate -s 3300M $IMG
e2fsck -fy $IMG > /dev/null 2>&1 || true
resize2fs $IMG > /dev/null 2>&1 || true
e2fsck -fy -E unshare_blocks $IMG > /dev/null 2>&1 || true
resize2fs $IMG > /dev/null 2>&1 || true
e2fsck -fy $IMG > /dev/null 2>&1 || true
tune2fs -l $IMG | grep -q shared_blocks && { echo "shared_blocks still present"; exit 1; }

echo "[device] mounting and installing files"
mkdir -p mnt
mount -o loop,rw $IMG mnt
R=mnt/system
# remove files from older versions of this project, if any
rm -f $R/etc/init/tailscaled.rc $R/bin/despertador-net.sh
cp tailscaled tailscale $R/bin/
cp rewake-boot.sh $R/bin/rewake-boot.sh
cp rewake.rc $R/etc/init/rewake.rc
cp hosts $R/etc/hosts
cp resolv.conf $R/etc/resolv.conf
CIL=$R/etc/selinux/plat_sepolicy.cil
grep -q "rewake: allow init" $CIL || cat sepolicy.cil >> $CIL
chown root:root $R/bin/tailscaled $R/bin/tailscale $R/etc/init/rewake.rc $R/etc/hosts $R/etc/resolv.conf
chown root:shell $R/bin/rewake-boot.sh
chmod 755 $R/bin/tailscaled $R/bin/tailscale $R/bin/rewake-boot.sh
chmod 644 $R/etc/init/rewake.rc $R/etc/hosts $R/etc/resolv.conf
chcon u:object_r:system_file:s0 $R/bin/tailscaled $R/bin/tailscale $R/bin/rewake-boot.sh \
  $R/etc/init/rewake.rc $R/etc/hosts $R/etc/resolv.conf
ls -lZ $R/bin/tailscale* $R/bin/rewake-boot.sh $R/etc/init/rewake.rc
umount mnt
e2fsck -fy $IMG > /dev/null 2>&1 || true

echo "[device] validating the SELinux policy still compiles"
V=$(cat /vendor/etc/selinux/plat_sepolicy_vers.txt)
mount -o loop,ro $IMG mnt
SE=mnt/system/etc/selinux
SX=mnt/system/system_ext/etc/selinux
EXTRA=""
[ -f $SE/mapping/$V.compat.cil ] && EXTRA="$SE/mapping/$V.compat.cil"
[ -f $SX/system_ext_sepolicy.cil ] && EXTRA="$EXTRA $SX/system_ext_sepolicy.cil"
[ -f $SX/mapping/$V.cil ] && EXTRA="$EXTRA $SX/mapping/$V.cil"
[ -f $SX/mapping/$V.compat.cil ] && EXTRA="$EXTRA $SX/mapping/$V.compat.cil"
secilc $SE/plat_sepolicy.cil -m -M true -G -N -c 30 \
  $SE/mapping/$V.cil $EXTRA \
  /vendor/etc/selinux/plat_pub_versioned.cil /vendor/etc/selinux/vendor_sepolicy.cil \
  -o $W/policy.test -f /dev/null
umount mnt
rm -f $W/policy.test
echo "[device] policy OK"
sha256sum $IMG
