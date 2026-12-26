#!/usr/bin/env bash
# Arranca un servidor Samba de usar y tirar, para probar la red local contra uno de verdad. Los datos de acceso no protegen nada.
set -euo pipefail
sudo apt-get update -q > /dev/null
sudo apt-get install -y -q samba > /dev/null
sudo systemctl stop smbd nmbd 2> /dev/null || true
sitio=$(mktemp -d)
mkdir -p "$sitio"/{datos,estado}
chmod -R 777 "$sitio"
cat > "$sitio/smb.conf" <<CONF
[global]
 workgroup = CASA
 smb ports = 4450
 private dir = $sitio/estado
 lock directory = $sitio/estado
 state directory = $sitio/estado
 cache directory = $sitio/estado
 pid directory = $sitio/estado
 log file = $sitio/estado/log
 map to guest = Bad User
[DATOS]
 path = $sitio/datos
 writable = yes
CONF
id ana > /dev/null 2>&1 || sudo useradd --no-create-home --shell /usr/sbin/nologin ana
printf 'secreta\nsecreta\n' | sudo smbpasswd -c "$sitio/smb.conf" -s -a ana
sudo mkdir -p /run/samba
sudo smbd -s "$sitio/smb.conf" -D
for _ in $(seq 20); do (echo > /dev/tcp/127.0.0.1/4450) 2> /dev/null && exit 0; sleep 0.5; done
echo "Samba no ha arrancado"
sudo cat "$sitio"/estado/log* || true
exit 1
