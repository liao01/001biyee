#!/usr/bin/env bash
# 为公网 IP 申请 Let's Encrypt 证书并自动续期。用法：
#   lyw_https.sh install            申请证书、切换 443、安装续期定时器
#   lyw_https.sh renew              由定时器调用；证书更新后重载 Nginx
#   lyw_https.sh rollback BACKUP_ID 恢复安装前的 Nginx 配置并停用定时器
# install 会接受 Let's Encrypt 订户协议，不登记邮箱。
set -euo pipefail

ip=${LYW_PUBLIC_IP:-42.193.184.77}
dify_root=${LYW_DIFY_ROOT:-/opt/dify}
state_root=${LYW_STATE_ROOT:-/opt/lyw}
nginx_container=${LYW_NGINX_CONTAINER:-dify-nginx-1}
# 以下覆盖项仅供隔离测试使用，生产不设置。
certbot_image=${LYW_CERTBOT_IMAGE:-certbot/certbot:v5.12.1}
https_connect=${LYW_HTTPS_CONNECT:-127.0.0.1:443}
read -r -a certbot_run_args <<< "${LYW_CERTBOT_RUN_ARGS:-}"
read -r -a certbot_args <<< "${LYW_CERTBOT_ARGS:-}"
read -r -a curl_args <<< "${LYW_CURL_ARGS:-}"
systemd_dir=${LYW_SYSTEMD_DIR:-/etc/systemd/system}

script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
conf_d=$dify_root/nginx/conf.d
letsencrypt=$dify_root/volumes/certbot/conf
webroot=$dify_root/volumes/certbot/www
https_dir=$state_root/https
files=(default.conf default.conf.template lyw-android.conf lyw-https.conf)

certbot() {
  docker run --rm --memory 256m "${certbot_run_args[@]}" \
    -v "$letsencrypt:/etc/letsencrypt" -v "$webroot:/var/www/html" \
    "$certbot_image" "$@" "${certbot_args[@]}"
}

reload_nginx() {
  docker exec "$nginx_container" nginx -t && docker exec "$nginx_container" nginx -s reload
}

issue() {
  certbot certonly --non-interactive --agree-tos --register-unsafely-without-email \
    --webroot --webroot-path /var/www/html --ip-address "$ip" \
    --preferred-profile shortlived --cert-name lyw-ip "$@"
}

restore() {
  local backup_dir=$1 name
  for name in "${files[@]}"; do
    if [ -f "$backup_dir/$name" ]; then cp -p -- "$backup_dir/$name" "$conf_d/$name"; else rm -f -- "$conf_d/$name"; fi
  done
  reload_nginx
}

install_https() {
  local backup_id backup_dir name probe
  for name in "$conf_d/default.conf" "$conf_d/default.conf.template" "$script_dir/lyw-https.conf"; do test -f "$name"; done
  if [ -e "$conf_d/lyw-https.conf" ]; then echo "HTTPS already installed" >&2; exit 1; fi
  docker image inspect "$certbot_image" >/dev/null 2>&1 || docker pull "$certbot_image"

  backup_id=$(date -u +%Y%m%dT%H%M%SZ)-https
  backup_dir=$state_root/backups/$backup_id
  install -d -m 700 "$backup_dir"
  for name in "${files[@]}"; do if [ -f "$conf_d/$name" ]; then cp -p -- "$conf_d/$name" "$backup_dir/"; fi; done
  (cd "$backup_dir" && sha256sum -- * > SHA256SUMS)
  echo "backup_id=$backup_id"
  trap 'echo "install failed; restoring '"$backup_id"'" >&2; restore "'"$backup_dir"'"' ERR

  # 80 端口只新增 ACME 校验路径；模板同步修改，容器重建后仍然有效。
  python3 - "$conf_d/default.conf" "$conf_d/default.conf.template" <<'PY'
from pathlib import Path
import sys

marker = "# BEGIN LYW ROUTES"
block = "location ^~ /.well-known/acme-challenge/ { root /var/www/html; default_type text/plain; }\n"
for name in sys.argv[1:]:
    path = Path(name)
    text = path.read_text(encoding="utf-8")
    if text.count(marker) != 1:
        raise SystemExit(f"expected exactly one LYW route block: {path}")
    if block not in text:
        path.write_text(text.replace(marker, block + marker), encoding="utf-8")
PY
  reload_nginx
  sleep 1
  install -d -m 755 "$webroot/.well-known/acme-challenge"
  probe=lyw-probe-$backup_id
  echo "$probe" > "$webroot/.well-known/acme-challenge/$probe"
  chmod 644 "$webroot/.well-known/acme-challenge/$probe"
  # 从容器内访问，避免依赖宿主机能否回连自己的公网 IP；真实公网可达性由下面的演练申请验证。
  docker exec "$nginx_container" curl -fsS -m 10 "http://127.0.0.1/.well-known/acme-challenge/$probe" | grep -qx "$probe"
  rm -f -- "$webroot/.well-known/acme-challenge/$probe"

  issue --dry-run
  issue

  cp -- "$script_dir/lyw-https.conf" "$conf_d/lyw-https.conf"
  chmod 600 "$conf_d/lyw-https.conf"
  rm -f -- "$conf_d/lyw-android.conf"
  reload_nginx
  sleep 1
  # 使用系统信任的根证书校验，不加 -k。
  curl -fsS -m 15 -o /dev/null --connect-to "$ip:443:$https_connect" "${curl_args[@]}" "https://$ip/travel/"

  install -d -m 700 "$https_dir"
  install -m 700 "${BASH_SOURCE[0]}" "$https_dir/lyw_https.sh"
  cat > "$systemd_dir/lyw-https-renew.service" <<UNIT
[Unit]
Description=Renew the LYW public IP certificate
After=docker.service network-online.target
Wants=network-online.target

[Service]
Type=oneshot
ExecStart=$https_dir/lyw_https.sh renew
UNIT
  cat > "$systemd_dir/lyw-https-renew.timer" <<'UNIT'
[Unit]
Description=Check the LYW public IP certificate every 6 hours

[Timer]
OnCalendar=*-*-* 00/6:17:00
RandomizedDelaySec=20m
Persistent=true

[Install]
WantedBy=timers.target
UNIT
  systemctl daemon-reload
  systemctl enable --now lyw-https-renew.timer
  trap - ERR
  echo "installed backup_id=$backup_id"
}

renew() {
  local cert=$letsencrypt/live/lyw-ip/fullchain.pem before status=0
  before=$(sha256sum "$cert")
  certbot renew --non-interactive --no-random-sleep-on-renew --cert-name lyw-ip || status=$?
  # 即使上次重载失败，每次也重载一次，保证 Nginx 使用磁盘上的最新证书。
  reload_nginx
  if [ "$before" != "$(sha256sum "$cert")" ]; then echo "certificate renewed"; fi
  # 剩余不足两天说明续期连续失败，让服务状态变为 failed，便于发现。
  openssl x509 -in "$cert" -noout -enddate -checkend 172800
  return "$status"
}

rollback() {
  local backup_id=${1:?usage: rollback BACKUP_ID}
  local backup_dir=$state_root/backups/$backup_id
  test -f "$backup_dir/SHA256SUMS"
  (cd "$backup_dir" && sha256sum -c --quiet SHA256SUMS)
  systemctl disable --now lyw-https-renew.timer 2>/dev/null || true
  restore "$backup_dir"
  echo "restored backup_id=$backup_id"
}

case "${1:-}" in
  install) install_https ;;
  renew) renew ;;
  rollback) rollback "${2:-}" ;;
  *) echo "usage: $0 install | renew | rollback BACKUP_ID" >&2; exit 2 ;;
esac
