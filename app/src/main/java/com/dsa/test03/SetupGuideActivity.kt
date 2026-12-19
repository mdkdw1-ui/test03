package com.dsa.test03

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class SetupGuideActivity : AppCompatActivity() {

    private val guideText = """오라클 서버 상태 API 설치 안내 (v2 · 2026-12)

경량 Python 스크립트 하나로 CPU·메모리·디스크·네트워크·서비스·
Docker·열린 포트·엔드포인트·로그를 한 번에 보냅니다. 표준 라이브러리만
사용하므로 AMD Micro / RAM 1GB 환경에서도 부담이 거의 없습니다.
기존 v1 스크립트를 그대로 쓰는 서버도 앱에서 계속 정상 표시됩니다.

[설치 방법]

1) 아래 스크립트를 oracle-status.py 파일로 서버에 저장합니다.
2) TOKEN 값을 길고 임의적인 문자열(16자 이상)로 바꿉니다.
   (~/oracle-status.token 파일에 한 줄로 두면 스크립트를 교체해도 토큰이 유지됩니다.)
3) python3 oracle-status.py 로 실행합니다. (기본 포트 8088)
4) 앱에서 서버 추가 시 경로를 /status 로 설정하고, 스크립트의 TOKEN과
   같은 값을 토큰 칸에 입력합니다. 토큰이 다르면 401로 거부됩니다.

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

[원격 재시작 버튼 설정 (선택)]
스크립트의 RESTART_SERVICES 에 허용할 서비스 이름을 적고, 아래 sudoers
파일로 그 서비스들만 sudo -n restart 를 허용하면 앱 카드에 재시작 버튼이
나타납니다.

/etc/sudoers.d/oracle-status 파일 (sudo visudo -f 로 편집):

ubuntu ALL=(root) NOPASSWD: /usr/bin/systemctl restart myapi
ubuntu ALL=(root) NOPASSWD: /usr/bin/systemctl restart innertube-service

(서버에서 command -v systemctl 로 실제 경로를 확인해 맞춰 주세요.)
도커 컨테이너 재시작은 RESTART_DOCKER = True 이고 docker 명령 권한이
있으면 앱에 자동으로 버튼이 나타납니다.
스크립트를 고친 뒤에는 sudo systemctl restart oracle-status 로 반영합니다.

[API 응답 예시 (v2)]
{
  "online": true, "version": 2,
  "cpu_percent": 23.5, "cpu_cores": 4, "load_avg": [0.52, 0.41, 0.33],
  "mem_percent": 45.2, "mem_used_mb": 435, "mem_total_mb": 963, "swap_percent": 0.0,
  "disk_percent": 67.8, "disk_used_gb": 31.5, "disk_total_gb": 46.5,
  "uptime_seconds": 86400,
  "net_rx_bps": 10240, "net_tx_bps": 2048, "net_rx_total": 123456789, "net_tx_total": 9876543,
  "services": ["myapi", "oracle-status"],
  "service_states": [{"name": "myapi", "active": "active", "sub": "running", "restartable": true}],
  "docker": [{"name": "nginx", "image": "nginx:alpine", "state": "running", "status": "Up 2 hours", "restartable": true}],
  "ports": [{"port": 5000, "name": "myapi"}],
  "endpoints": [{"name": "myapi /translate", "url": "http://127.0.0.1:5000/translate", "ok": true, "status": 400, "latency_ms": 8}],
  "actions": [{"id": "restart_service:myapi", "label": "myapi 재시작", "kind": "restart_service", "target": "myapi"}],
  "logs": ["..."], "instance_logs": ["..."]
}
※ 4xx 응답(예: 400/401)은 서버가 살아 응답한 것이므로 엔드포인트 점검에서 정상(녹색)으로 표시됩니다.

[Python 스크립트]

#!/usr/bin/env python3
# oracle-status.py - 오라클 서버 상태 API v2 (2026-12)
# 외부 라이브러리 없이 파이썬 표준 라이브러리만 사용합니다.
import hmac, json, os, re, shutil, subprocess, sys, threading, time
import urllib.request, urllib.error
from concurrent.futures import ThreadPoolExecutor
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

TOKEN = '여기에-긴-토큰-입력'

# 스크립트를 새 파일로 교체해도 토큰이 사라지지 않게,
# ~/oracle-status.token 파일이 있으면 그 값을 우선 씁니다.
try:
    with open(os.path.expanduser('~/oracle-status.token')) as _f:
        _saved = _f.read().strip()
    if len(_saved) >= 16:
        TOKEN = _saved
except Exception:
    pass

# ---- 선택 설정: 앱의 원격 재시작 버튼 ----
# sudo -n systemctl restart 를 허용할 서비스 (sudoers 설정은 설치 안내 참고)
RESTART_SERVICES = ('myapi', 'innertube-service')
# 도커 컨테이너 원격 재시작 허용 여부 (docker 명령 권한이 있을 때)
RESTART_DOCKER = True
# 카드에 표시할 로컬 엔드포인트 점검 목록 (이름, 주소)
ENDPOINTS = (
    ('myapi /translate', 'http://127.0.0.1:5000/translate'),
    ('myapi /resolve', 'http://127.0.0.1:5000/resolve'),
    ('innertube /resolve', 'http://127.0.0.1:8787/resolve'),
)
PORT_NAMES = {
    22: 'ssh', 80: 'http', 443: 'https', 3000: 'web', 3306: 'mysql',
    5000: 'myapi', 5432: 'postgres', 6379: 'redis', 8000: 'http-alt',
    8080: 'http-alt', 8088: 'oracle-status', 8787: 'innertube',
    9000: 'portainer', 41641: 'tailscale',
}

# 앱 카드에는 직접 설치한 서비스(royal2, myapi 등)를 앞에 둡니다.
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
            if ':' not in line:
                continue
            k, v = line.split(':', 1)
            info[k.strip()] = int(v.split()[0])
    total = info.get('MemTotal') or 0
    avail = info.get('MemAvailable', info.get('MemFree', 0))
    pct = round(100 * (1 - avail / total), 1) if total else 0
    used_mb = round((total - avail) / 1024.0) if total else 0
    total_mb = round(total / 1024.0) if total else 0
    swap_total = info.get('SwapTotal', 0)
    swap_free = info.get('SwapFree', 0)
    swap_pct = round(100 * (1 - swap_free / swap_total), 1) if swap_total else 0
    return pct, used_mb, total_mb, swap_pct


def disk():
    t, u, _ = shutil.disk_usage('/')
    pct = round(100 * u / t, 1) if t else 0
    gb = 1024.0 ** 3
    return pct, round(u / gb, 2), round(t / gb, 2)


def uptime():
    # 스크립트 실행 시간이 아니라 서버 자체 업타임입니다.
    with open('/proc/uptime') as f:
        return int(float(f.readline().split()[0]))


def load_avg():
    try:
        return [round(x, 2) for x in os.getloadavg()]
    except Exception:
        return []


def cpu_cores():
    try:
        return os.cpu_count() or 0
    except Exception:
        return 0


_net_lock = threading.Lock()
_net_prev = {'t': None, 'rx': 0, 'tx': 0}


def net_stats():
    rx = tx = 0
    try:
        with open('/proc/net/dev') as f:
            lines = f.readlines()[2:]
        for line in lines:
            if ':' not in line:
                continue
            name, rest = line.split(':', 1)
            if name.strip() == 'lo':
                continue
            cols = rest.split()
            if len(cols) >= 9:
                rx += int(cols[0])
                tx += int(cols[8])
    except Exception:
        return {'net_rx_bps': 0, 'net_tx_bps': 0, 'net_rx_total': 0, 'net_tx_total': 0}
    now = time.monotonic()
    with _net_lock:
        prev_t = _net_prev['t']
        rx_bps = tx_bps = 0
        if prev_t is not None:
            dt = now - prev_t
            if dt > 0.05:
                drx = rx - _net_prev['rx']
                dtx = tx - _net_prev['tx']
                if drx >= 0:
                    rx_bps = int(round(drx / dt))
                if dtx >= 0:
                    tx_bps = int(round(dtx / dt))
        _net_prev.update(t=now, rx=rx, tx=tx)
    return {'net_rx_bps': rx_bps, 'net_tx_bps': tx_bps,
            'net_rx_total': rx, 'net_tx_total': tx}


def _fill_restart_services(states):
    seen = {s['name'] for s in states}
    missing = [n for n in RESTART_SERVICES if n not in seen]
    if not missing:
        return states
    vals = []
    try:
        r = subprocess.run(['systemctl', 'is-active'] + list(missing),
                           capture_output=True, timeout=1.0)
        vals = (r.stdout or b'').decode(errors='ignore').strip().split('\n')
    except Exception:
        vals = []
    for i, name in enumerate(missing):
        active = vals[i].strip() if i < len(vals) and vals[i].strip() else 'unknown'
        states.append({'name': name, 'active': active, 'sub': '',
                       'description': '', 'restartable': True})
    return states


def service_info():
    try:
        out = subprocess.check_output(
            ['systemctl', 'list-units', '--type=service',
             '--state=running,failed', '--no-legend', '--no-pager', '--plain'],
            timeout=1.5).decode(errors='ignore')
    except Exception:
        return [], _fill_restart_services([])
    rows = []
    for line in out.strip().split('\n'):
        parts = line.split(None, 4)
        if len(parts) < 4:
            continue
        unit, load, active, sub = parts[0], parts[1], parts[2], parts[3]
        desc = parts[4] if len(parts) > 4 else ''
        name = unit[:-8] if unit.endswith('.service') else unit
        rows.append((name, active, sub, desc))
    custom = [r for r in rows if not r[0].startswith(SYSTEM_PREFIXES)]
    system = [r for r in rows if r[0].startswith(SYSTEM_PREFIXES)]
    failed_custom = [r for r in custom if r[1] == 'failed']
    running_custom = [r for r in custom if r[1] != 'failed']
    failed_system = [r for r in system if r[1] == 'failed']
    services = [r[0] for r in (failed_custom + running_custom + system)][:10]
    states = []
    seen = set()

    def add(items, limit=12):
        for (n, a, s, d) in items:
            if n in seen or len(states) >= limit:
                continue
            seen.add(n)
            states.append({'name': n, 'active': a, 'sub': s,
                           'description': d[:80],
                           'restartable': n in RESTART_SERVICES})
    add(failed_custom)
    add(running_custom)
    add(failed_system)
    add(system)
    _fill_restart_services(states)
    return services, states


def docker_info():
    try:
        out = subprocess.check_output(
            ['docker', 'ps', '-a', '--format',
             '{{.Names}}|{{.Image}}|{{.State}}|{{.Status}}'],
            timeout=1.5, stderr=subprocess.DEVNULL).decode(errors='ignore')
    except Exception:
        return []
    items = []
    for line in out.strip().split('\n'):
        if not line.strip():
            continue
        p = line.split('|')
        if len(p) < 3 or not p[0].strip():
            continue
        items.append({
            'name': p[0].strip(),
            'image': p[1].strip()[:80],
            'state': p[2].strip(),
            'status': (p[3].strip() if len(p) > 3 else '')[:80],
            'restartable': bool(RESTART_DOCKER),
        })
        if len(items) >= 15:
            break
    return items


def listening_ports():
    ports = set()
    for path in ('/proc/net/tcp', '/proc/net/tcp6'):
        try:
            with open(path) as f:
                next(f, None)
                for line in f:
                    cols = line.split()
                    if len(cols) < 4 or cols[3] != '0A':
                        continue
                    try:
                        port = int(cols[1].rsplit(':', 1)[1], 16)
                    except Exception:
                        continue
                    if 1 <= port <= 65535:
                        ports.add(port)
        except Exception:
            pass
    return [{'port': p, 'name': PORT_NAMES.get(p, ''), 'process': ''}
            for p in sorted(ports)[:20]]


def probe_endpoint(name, url, timeout=1.5):
    start = time.monotonic()
    status = 0
    try:
        req = urllib.request.Request(url, headers={'User-Agent': 'oracle-status-probe'})
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                status = r.status
        except urllib.error.HTTPError as e:
            # 4xx 응답도 서버 프로세스가 살아 응답했다는 뜻입니다.
            status = e.code
    except Exception:
        status = 0
    ms = int(round((time.monotonic() - start) * 1000))
    return {'name': name, 'url': url, 'ok': 0 < status < 500,
            'status': status, 'latency_ms': ms}


def endpoint_checks():
    if not ENDPOINTS:
        return []
    workers = min(4, len(ENDPOINTS))
    with ThreadPoolExecutor(max_workers=workers) as ex:
        return list(ex.map(lambda e: probe_endpoint(e[0], e[1]), ENDPOINTS))


def instance_logs():
    # 오라클 인스턴스 생성 시도 로그를 보여줍니다. 이름에 관련 단어가 있거나
    # 최근 줄에 관련 단어가 있는 .log 파일과 journal 최근 줄을 봅니다.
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
        try:
            for dirpath, dirnames, filenames in os.walk(root):
                depth = dirpath[len(root):].count(os.sep)
                if depth >= 2:
                    dirnames[:] = []
                dirnames[:] = [d for d in dirnames
                               if not d.startswith('.') and d != 'venv'
                               and d != '__pycache__']
                for name in filenames:
                    if name.endswith('.log'):
                        paths.append(os.path.join(dirpath, name))
        except Exception:
            pass

    def mtime(p):
        try:
            return os.path.getmtime(p)
        except Exception:
            return 0

    paths = [p for p in paths if os.path.basename(p) != 'oracle-status.log']
    ordered = sorted(paths, key=mtime, reverse=True)
    named = [p for p in ordered
             if any(k in os.path.basename(p).lower() for k in name_keys)]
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
    if not lines:
        try:
            out = subprocess.check_output(
                ['journalctl', '-n', '300', '--no-pager', '-o', 'cat'],
                timeout=1.5).decode(errors='ignore')
            hits = [l.strip() for l in out.splitlines()
                    if any(k in l.lower() for k in line_keys)]
            lines += ['journal: ' + l[:160] for l in hits[-5:]]
        except Exception:
            pass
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
            timeout=1.5).decode(errors='ignore')
        return [l[:200] for l in out.strip().split('\n') if l][:5]
    except Exception:
        return []


def build_actions(states, containers):
    actions = []
    for st in states:
        if st.get('restartable'):
            actions.append({'id': 'restart_service:' + st['name'],
                            'label': st['name'] + ' 재시작',
                            'kind': 'restart_service', 'target': st['name']})
    for c in containers:
        if c.get('restartable'):
            actions.append({'id': 'restart_container:' + c['name'],
                            'label': c['name'] + ' 재시작',
                            'kind': 'restart_container', 'target': c['name']})
    return actions[:8]


def _safe_result(future, default):
    try:
        return future.result(timeout=2.5)
    except Exception:
        return default


def collect_status():
    with ThreadPoolExecutor(max_workers=8) as ex:
        f_cpu = ex.submit(cpu)
        f_mem = ex.submit(mem)
        f_disk = ex.submit(disk)
        f_net = ex.submit(net_stats)
        f_svc = ex.submit(service_info)
        f_docker = ex.submit(docker_info)
        f_ports = ex.submit(listening_ports)
        f_eps = ex.submit(endpoint_checks)
        f_ilog = ex.submit(instance_logs)
        f_logs = ex.submit(logs)
        cpu_pct = _safe_result(f_cpu, 0)
        mem_pct, mem_used, mem_total, swap_pct = _safe_result(f_mem, (0, 0, 0, 0))
        disk_pct, disk_used, disk_total = _safe_result(f_disk, (0, 0, 0))
        net = _safe_result(f_net, {})
        services, states = _safe_result(f_svc, ([], []))
        containers = _safe_result(f_docker, [])
        ports = _safe_result(f_ports, [])
        endpoints = _safe_result(f_eps, [])
        ilogs = _safe_result(f_ilog, [])
        recent_logs = _safe_result(f_logs, [])
    return {
        'online': True,
        'version': 2,
        'cpu_percent': cpu_pct,
        'cpu_cores': cpu_cores(),
        'load_avg': load_avg(),
        'mem_percent': mem_pct,
        'mem_used_mb': mem_used,
        'mem_total_mb': mem_total,
        'swap_percent': swap_pct,
        'disk_percent': disk_pct,
        'disk_used_gb': disk_used,
        'disk_total_gb': disk_total,
        'uptime_seconds': uptime(),
        'net_rx_bps': net.get('net_rx_bps', 0),
        'net_tx_bps': net.get('net_tx_bps', 0),
        'net_rx_total': net.get('net_rx_total', 0),
        'net_tx_total': net.get('net_tx_total', 0),
        'services': services,
        'service_states': states,
        'docker': containers,
        'ports': ports,
        'endpoints': endpoints,
        'actions': build_actions(states, containers),
        'logs': recent_logs,
        'instance_logs': ilogs,
    }


_SAFE_TARGET = re.compile(r'^[A-Za-z0-9][A-Za-z0-9_.@-]{0,63}\Z')


def run_action(kind, target):
    if not isinstance(target, str) or not _SAFE_TARGET.match(target):
        return False, '잘못된 대상 이름'
    if kind == 'restart_service':
        if target not in RESTART_SERVICES:
            return False, target + ' 서비스는 원격 재시작이 허용되지 않았습니다'
        is_root = hasattr(os, 'geteuid') and os.geteuid() == 0
        if is_root or not shutil.which('sudo'):
            cmd = ['systemctl', 'restart', target]
        else:
            cmd = ['sudo', '-n', 'systemctl', 'restart', target]
        timeout = 20
    elif kind == 'restart_container':
        if not RESTART_DOCKER:
            return False, '도커 원격 재시작이 꺼져 있습니다'
        cmd = ['docker', 'restart', target]
        timeout = 25
    else:
        return False, '지원하지 않는 동작'
    try:
        r = subprocess.run(cmd, capture_output=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        return False, '시간 초과 - 명령이 끝나지 않았습니다'
    except Exception as e:
        return False, '실행 실패 - ' + type(e).__name__
    if r.returncode == 0:
        return True, target + ' 재시작 완료'
    err = ((r.stderr or b'') + b' ' + (r.stdout or b'')).decode(errors='ignore').strip()
    if 'password is required' in err:
        err = 'sudo 권한 필요 - 설치 안내의 sudoers 설정을 확인하세요'
    return False, (err[:160] or '명령이 실패했습니다 (code ' + str(r.returncode) + ')')


def parse_action(body):
    try:
        req = json.loads(body.decode('utf-8'))
    except Exception:
        return None
    if not isinstance(req, dict):
        return None
    if isinstance(req.get('kind'), str) and isinstance(req.get('target'), str):
        return req['kind'], req['target']
    aid = req.get('id')
    if isinstance(aid, str) and ':' in aid:
        kind, target = aid.split(':', 1)
        return kind, target
    return None


class H(BaseHTTPRequestHandler):
    timeout = 10  # 멈춘 연결이 서버 전체를 막지 않게

    def _send_json(self, code, data):
        b = json.dumps(data, ensure_ascii=False).encode('utf-8')
        self.send_response(code)
        self.send_header('Content-Type', 'application/json; charset=utf-8')
        self.send_header('Content-Length', str(len(b)))
        self.end_headers()
        self.wfile.write(b)

    def _token_ok(self):
        given = self.headers.get('X-Status-Token') or ''
        return hmac.compare_digest(given, TOKEN)

    def do_GET(self):
        if not self._token_ok():
            self.send_response(401)
            self.end_headers()
            return
        try:
            data = collect_status()
        except Exception as e:
            data = {'online': True, 'version': 2, 'error': type(e).__name__}
        self._send_json(200, data)

    def do_POST(self):
        if not self._token_ok():
            self.send_response(401)
            self.end_headers()
            return
        if self.path.split('?', 1)[0].rstrip('/') != '/action':
            self._send_json(404, {'ok': False, 'message': '알 수 없는 경로'})
            return
        try:
            size = int(self.headers.get('Content-Length') or '0')
        except Exception:
            size = 0
        if size < 0 or size > 4096:
            self._send_json(400, {'ok': False, 'message': '요청이 너무 큽니다'})
            return
        body = self.rfile.read(size) if size else b''
        parsed = parse_action(body)
        if not parsed:
            self._send_json(400, {'ok': False, 'message': '동작 형식이 올바르지 않습니다'})
            return
        kind, target = parsed
        ok, message = run_action(kind, target)
        self._send_json(200 if ok else 502, {'ok': bool(ok), 'message': message})

    def log_message(self, *a):
        pass


if __name__ == '__main__':
    if len(TOKEN) < 16 or TOKEN.startswith('여기에'):
        sys.exit('TOKEN 값을 긴 문자열로 바꾼 뒤 실행하세요.')
    ThreadingHTTPServer.daemon_threads = True
    ThreadingHTTPServer.allow_reuse_address = True
    _port = int(os.environ.get('STATUS_PORT', '8088'))
    _host = os.environ.get('STATUS_HOST', '0.0.0.0')
    ThreadingHTTPServer((_host, _port), H).serve_forever()

※ API가 없는 서버도 등록만 하면 HTTP 응답 여부와 응답 시간만이라도 표시됩니다.""".trimIndent()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup_guide)
        setupInsets()

        val textView = findViewById<TextView>(R.id.guideText)
        textView.text = guideText

        findViewById<Button>(R.id.closeButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.copyGuideButton).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("oracle-status-guide", guideText))
            Toast.makeText(this, "안내와 스크립트를 복사했습니다", Toast.LENGTH_SHORT).show()
        }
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
