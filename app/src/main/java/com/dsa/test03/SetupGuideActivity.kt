package com.dsa.test03

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class SetupGuideActivity : AppCompatActivity() {

private val guideText = """
오라클 서버 상태 API 설치 안내

경량 Python 스크립트를 서버에 설치하세요.
외부 라이브러리 없이 파이썬 표준 라이브러리만 사용하므로
AMD Micro / RAM 1GB 환경에서도 부담이 거의 없습니다.

[설치 방법]

아래 스크립트를 oracle-status.py 파일로 서버에 저장합니다.

python3 oracle-status.py 로 실행합니다. (기본 포트 8088)

앱에서 서버 추가 시 경로를 /status 로 설정하고, 아래 스크립트의 TOKEN과 같은 값을 토큰 칸에 입력합니다. 토큰이 다르면 401로 거부됩니다.

[systemd 서비스 등록 예시]
/etc/systemd/system/oracle-status.service 파일:

[Unit]
Description=Oracle Status API
After=network.target

[Service]
ExecStart=/usr/bin/python3 /opt/oracle-status.py
Restart=always

[Install]
WantedBy=multi-user.target

sudo systemctl daemon-reload
sudo systemctl enable --now oracle-status

[API 응답 예시]
{
"online": true,
"cpu_percent": 23.5,
"mem_percent": 45.2,
"disk_percent": 67.8,
"uptime_seconds": 86400,
"services": ["nginx", "mysql"],
"logs": ["last log lines..."]
}

[Python 스크립트]

#!/usr/bin/env python3
import hmac, json, shutil, subprocess, sys, time
from http.server import BaseHTTPRequestHandler, HTTPServer

TOKEN = '여기에-긴-토큰-입력'

# 앱 카드에는 앞 5개만 보이므로, 시스템 기본 서비스보다
# 직접 설치한 서비스(royal2, myapi 등)를 앞에 둡니다.
SYSTEM_PREFIXES = (
    'systemd-', 'user@', 'session-', 'dbus', 'polkit', 'accounts-daemon',
    'cron', 'rsyslog', 'snapd', 'unattended-upgrades', 'multipathd',
    'irqbalance', 'ModemManager', 'networkd-dispatcher', 'udisks2',
    'upower', 'packagekit', 'fwupd', 'getty@', 'serial-getty@',
    'cloud-init', 'oracle-cloud-agent', 'osconfig-agent',
)

def read_cpu():
    with open('/proc/stat') as f:
        p = f.readline().split()
    return sum(int(x) for x in p[1:]), int(p[4]) + int(p[5])

def cpu():
    total1, idle1 = read_cpu()
    time.sleep(0.2)
    total2, idle2 = read_cpu()
    dt, di = total2 - total1, idle2 - idle1
    return round(100 * (1 - di / dt), 1) if dt else 0

def mem():
    info = {}
    with open('/proc/meminfo') as f:
        for line in f:
            k, v = line.split(':')
            info[k] = int(v.split()[0])
    avail = info.get('MemAvailable', info.get('MemFree', 0))
    return round(100 * (1 - avail / info['MemTotal']), 1) if info.get('MemTotal') else 0

def disk():
    t, u, _ = shutil.disk_usage('/')
    return round(100 * u / t, 1) if t else 0

def uptime():
    # 스크립트 실행 시간이 아니라 서버 자체 업타임입니다.
    with open('/proc/uptime') as f:
        return int(float(f.readline().split()[0]))

def services():
    try:
        out = subprocess.check_output(
            ['systemctl', 'list-units', '--type=service',
             '--state=running', '--no-legend', '--no-pager'],
            timeout=2).decode()
        names = [l.split()[0] for l in out.strip().split('\n') if l]
        custom = [n for n in names if not n.startswith(SYSTEM_PREFIXES)]
        system = [n for n in names if n.startswith(SYSTEM_PREFIXES)]
        return (custom + system)[:10]
    except Exception:
        return []

def logs():
    try:
        out = subprocess.check_output(
            ['journalctl', '-n', '5', '--no-pager', '-o', 'cat'],
            timeout=2).decode()
        return [l[:200] for l in out.strip().split('\n') if l][:5]
    except Exception:
        return []

class H(BaseHTTPRequestHandler):
    def do_GET(self):
        given = self.headers.get('X-Status-Token') or ''
        if not hmac.compare_digest(given, TOKEN):
            self.send_response(401)
            self.end_headers()
            return
        data = {
            'online': True,
            'cpu_percent': cpu(),
            'mem_percent': mem(),
            'disk_percent': disk(),
            'uptime_seconds': uptime(),
            'services': services(),
            'logs': logs(),
        }
        b = json.dumps(data).encode()
        self.send_response(200)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(b)))
        self.end_headers()
        self.wfile.write(b)

    def log_message(self, *a):
        pass

if __name__ == '__main__':
    if len(TOKEN) < 16 or TOKEN.startswith('여기에'):
        sys.exit('TOKEN 값을 긴 문자열로 바꾼 뒤 실행하세요.')
    HTTPServer(('0.0.0.0', 8088), H).serve_forever()

※ API가 없는 서버도 등록만 하면 HTTP 응답 여부와 응답 시간만이라도 표시됩니다.
""".trimIndent()

override fun onCreate(savedInstanceState: Bundle?) {
super.onCreate(savedInstanceState)
setContentView(R.layout.activity_setup_guide)
setupInsets()

val textView = findViewById<TextView>(R.id.guideText)
textView.text = guideText

findViewById<Button>(R.id.closeButton).setOnClickListener { finish() }
}

private fun setupInsets() {
val root = findViewById<View>(R.id.rootLayout)
val basePadding = (16 * resources.displayMetrics.density).toInt()
ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
val bars = insets.getInsets(
WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
)
view.setPadding(
basePadding + bars.left,
basePadding + bars.top,
basePadding + bars.right,
basePadding + bars.bottom
)
insets
}
}
}
