#!/usr/bin/env bash
# SSH、主机防火墙、登录防护与系统安全更新；以 root 执行。
set -euo pipefail
[[ "$EUID" -eq 0 ]] || { echo '请使用 sudo 执行' >&2; exit 1; }

install -d -m 0755 /etc/ssh/sshd_config.d
cat > /etc/ssh/sshd_config.d/00-educycle.conf <<'EOF'
PermitRootLogin no
PubkeyAuthentication yes
PasswordAuthentication yes
KbdInteractiveAuthentication no
PermitEmptyPasswords no
MaxAuthTries 3
LoginGraceTime 30
X11Forwarding no
ClientAliveInterval 300
ClientAliveCountMax 2
LogLevel VERBOSE
EOF
chmod 0644 /etc/ssh/sshd_config.d/00-educycle.conf
/usr/sbin/sshd -t
systemctl reload ssh

ufw default deny incoming
ufw default allow outgoing
ufw allow 22/tcp comment 'SSH'
ufw allow 80/tcp comment 'HTTP'
ufw allow 443/tcp comment 'HTTPS'
ufw --force enable

cat > /etc/fail2ban/jail.d/educycle.local <<'EOF'
[sshd]
enabled = true
backend = systemd
port = 22
banaction = ufw
maxretry = 5
findtime = 10m
bantime = 1h
ignoreip = 127.0.0.1/8 ::1
EOF
fail2ban-client -t
systemctl enable --now fail2ban
systemctl restart fail2ban

cat > /etc/apt/apt.conf.d/20auto-upgrades <<'EOF'
APT::Periodic::Update-Package-Lists "1";
APT::Periodic::Unattended-Upgrade "1";
EOF
cat > /etc/apt/apt.conf.d/52educycle-unattended-upgrades <<'EOF'
Unattended-Upgrade::Automatic-Reboot "false";
EOF
systemctl enable --now apt-daily.timer apt-daily-upgrade.timer unattended-upgrades

cat > /etc/sysctl.d/60-educycle-security.conf <<'EOF'
kernel.dmesg_restrict = 1
kernel.kptr_restrict = 2
fs.protected_hardlinks = 1
fs.protected_symlinks = 1
net.ipv4.conf.all.accept_redirects = 0
net.ipv4.conf.default.accept_redirects = 0
net.ipv4.conf.all.send_redirects = 0
net.ipv4.conf.default.send_redirects = 0
net.ipv6.conf.all.accept_redirects = 0
net.ipv6.conf.default.accept_redirects = 0
EOF
sysctl -p /etc/sysctl.d/60-educycle-security.conf

install -d -m 0755 /etc/systemd/journald.conf.d
cat > /etc/systemd/journald.conf.d/educycle.conf <<'EOF'
[Journal]
SystemMaxUse=256M
RuntimeMaxUse=64M
MaxRetentionSec=14day
EOF
systemctl restart systemd-journald

cat > /etc/nginx/conf.d/educycle-security.conf <<'EOF'
server_tokens off;
client_max_body_size 60m;
add_header X-Content-Type-Options nosniff always;
add_header Referrer-Policy strict-origin-when-cross-origin always;
EOF
nginx -t
systemctl reload nginx
echo 'EDUCYCLE_SECURITY_READY'
