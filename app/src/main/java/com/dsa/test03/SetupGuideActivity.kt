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
User=ubuntu
WorkingDirectory=/home/ubuntu
ExecStart=/usr/bin/python3 /home/ubuntu/oracle-status.py
Restart=always
RestartSec=3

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
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

TOKEN = '여기에-긴-토큰-입력'

# 스크립트를 새 파일로 교체해도 토큰이 사라지지 않게,
# ~/oracle-status.token 파일이 있으면 그 값을 우선 씁니다.
# 교체 전에 기존 토큰을 이 파일에 한 줄로 넣어 두면 됩니다.
try:
    import os as _os
    with open(_os.path.expanduser('~/oracle-status.token')) as _f:
        _saved = _f.read().strip()
    if len(_saved) >= 16:
        TOKEN = _saved
except Exception:
    pass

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

def instance_logs():
    # 오라클 인스턴스 생성 시도 로그를 보여줍니다. 파일 이름을
    # oci*.log처럼 특정 이름으로 가정하지 않고, 홈과 /opt 아래
    # 두 단계까지의 .log 파일 중 이름에 관련 단어가 있거나
    # 최근 줄에 관련 단어가 있는 파일을 봅니다. systemd나
    # cron으로 돌면 파일이 아니라 journal에 남을 수 있어
    # journal 최근 줄도 함께 봅니다.
    import os
    name_keys = ('oci', 'instance', 'create', 'capacity',
                 'ampere', 'retry', 'oracle')
    line_keys = ('oci', 'instance', 'capacity', 'out of host',
                 'launch', 'ampere', 'a1.flex', '생성 시도')
    lines = []

    def tail(path, limit=65536):
        with open(path, 'rb') as f:
            f.seek(0, 2)
            size = f.tell()
            f.seek(max(0, size - limit))
            return f.read().decode(errors='ignore').splitlines()

    roots = [os.path.expanduser('~'), '/opt']
    paths = []
    for root in roots:
        for dirpath, dirnames, filenames in os.walk(root):
            depth = dirpath[len(root):].count(os.sep)
            if depth >= 2:
                dirnames[:] = []
            # 숨김 폴더와 가상환경은 건너뜁니다.
            dirnames[:] = [d for d in dirnames
                           if not d.startswith('.') and d != 'venv'
                           and d != '__pycache__']
            for name in filenames:
                if name.endswith('.log'):
                    paths.append(os.path.join(dirpath, name))
    def mtime(p):
        try:
            return os.path.getmtime(p)
        except Exception:
            return 0
    # 이 스크립트 자신의 로그는 후보에서 뺍니다. 이름에 oracle가
    # 들어 있어 재시작 때마다 가장 최근 파일이 되기 때문입니다.
    paths = [p for p in paths
             if os.path.basename(p) != 'oracle-status.log']
    ordered = sorted(paths, key=mtime, reverse=True)
    # 전체 로그 중 가장 최근 하나가 아니라, 인스턴스 생성과
    # 관련된 이름의 로그 중 가장 최근 하나만 보여줍니다.
    # 다른 프로그램 로그가 더 최근에 바뀌어도 현재 시도 로그가
    # 가려지지 않고, 옛 로그(예: oci_arm_launcher.log)도
    # 새 로그(예: oci_arm.log)와 섞이지 않습니다.
    named = [p for p in ordered
             if any(k in os.path.basename(p).lower()
                    for k in name_keys)]
    candidates = named[:1] if named else ordered[:30]
    for path in candidates:
        base = os.path.basename(path)
        try:
            recent = [l.strip() for l in tail(path) if l.strip()]
        except Exception:
            continue
        if named:
            picked = recent[-5:]
        else:
            picked = [l for l in recent[-50:]
                      if any(k in l.lower() for k in line_keys)][-5:]
        if picked:
            lines += [base + ': ' + l[:160] for l in picked]
            break
    # 파일에서 찾았으면 journal을 섞지 않습니다. journal의 옛
    # 줄이 현재 현황처럼 보일 수 있기 때문입니다.
    if not lines:
        try:
            out = subprocess.check_output(
                ['journalctl', '-n', '300', '--no-pager', '-o', 'cat'],
                timeout=2).decode(errors='ignore')
            hits = [l.strip() for l in out.splitlines()
                    if any(k in l.lower() for k in line_keys)]
            lines += ['journal: ' + l[:160] for l in hits[-5:]]
        except Exception:
            pass
    # 같은 줄이 파일과 journal에 겹치면 한 번만 보여줍니다.
    seen = set()
    unique = []
    for l in lines:
        body = l.split(': ', 1)[-1]
        if body in seen:
            continue
        seen.add(body)
        unique.append(l)
    return unique[-8:]

def logs():
    try:
        out = subprocess.check_output(
            ['journalctl', '-n', '5', '--no-pager', '-o', 'cat'],
            timeout=2).decode()
        return [l[:200] for l in out.strip().split('\n') if l][:5]
    except Exception:
        return []

class H(BaseHTTPRequestHandler):
    timeout = 10  # 멈춘 연결이 서버 전체를 막지 않게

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
            'instance_logs': instance_logs(),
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
    ThreadingHTTPServer.daemon_threads = True
    ThreadingHTTPServer.allow_reuse_address = True
    ThreadingHTTPServer(('0.0.0.0', 8088), H).serve_forever()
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
