"""无额外依赖的教学接口。Android模拟器访问 http://10.0.2.2:8765。

真机通过 USB 调试时，服务启动后会自动为已连接设备执行 adb reverse tcp:<port> tcp:<port>，并在后台每 2 秒检查一次；USB 重新插拔后会自动恢复转发（加 --no-adb-reverse 可关闭）。

AI 巡检助手（可选）：POST /api/ai/analyze 把应用算好的统计文本转发给大模型做解释/总结/建议。
API Key 只从电脑端环境变量读取（不在 APK 内）：AI_API_KEY（必填才启用）、AI_BASE_URL（默认 https://api.openai.com/v1，
兼容任意 OpenAI Chat Completions 协议服务）、AI_MODEL（默认 gpt-4o-mini）。未配置时接口返回 ok:false，应用自动降级为本地规则分析。
"""
import argparse
import json
import os
import shutil
import subprocess
import threading
import time
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit
import urllib.error
import urllib.request

lock = threading.Lock()
seen = set()
names = ['实验台电源', '通风设备', '消防应急照明', '实验室温湿度传感器',
         '东侧实验台多功能供电控制设备及安全保护模块', '门窗状态传感器', '网络交换机', '灭火器']

# ---------------- AI 巡检助手（可选的大模型接入） ----------------
# API Key 只从电脑端环境变量读取，不会写入 Android APK。
# 兼容 OpenAI Chat Completions 协议的任意服务（OpenAI / DeepSeek / 通义千问 / 本地 Ollama 等）。
AI_SYSTEM_PROMPT = (
    '你是校园设备巡检系统的数据分析助手。你只能基于用户提供的「统计文本」进行解释、总结和建议；'
    '所有数字必须与统计文本完全一致，不得自行计算、修改、补充或编造任何数字、设备、实验室、时间或事件。'
    '不要输出 SQL，不要声称你查询了数据库。若统计文本显示暂无数据，请明确说明暂无数据。'
    '当前版本没有独立维修工单数据，不能把异常巡检记录当作未解决维修工单。回答使用简体中文。'
)


def ai_settings():
    """读取大模型配置（仅电脑端环境变量，APK 内不保存任何 Key）。"""
    key = os.environ.get('AI_API_KEY', '').strip()
    base = os.environ.get('AI_BASE_URL', 'https://api.openai.com/v1').strip().rstrip('/')
    model = os.environ.get('AI_MODEL', 'gpt-4o-mini').strip()
    return key, base, model


def _extract_json_object(text):
    """从模型输出里提取 JSON 对象（容忍 ```json 代码块包裹）。"""
    t = text.strip()
    if t.startswith('```'):
        t = t.split('\n', 1)[1] if '\n' in t else t
        if t.endswith('```'):
            t = t[:-3]
    start, end = t.find('{'), t.rfind('}')
    if start < 0 or end <= start:
        return None
    try:
        return json.loads(t[start:end + 1])
    except Exception:
        return None


def call_ai(mode, question, intent, stats):
    """调用大模型：只发送程序算好的统计文本，模型不接触数据库、不执行 SQL。"""
    key, base, model = ai_settings()
    if not key:
        return {'ok': False, 'error': '电脑端未配置大模型：请设置环境变量 AI_API_KEY 后重启 backend/server.py；未配置时应用会使用本地规则分析。'}
    if mode == 'report':
        ask = (
            '【用户请求】%s\n【问题类型】%s\n\n【统计文本（唯一数据源）】\n%s\n\n'
            '请只输出一个 JSON 对象（不要 markdown 代码块、不要多余文字），格式：'
            '{"analysis": "重点异常情况分析（120~200字，必须引用统计文本中的真实数字）", '
            '"suggestions": "下周巡检建议（3~5条，用 1. 2. 3. 分点，120~200字）"}'
        ) % (question, intent, stats)
    else:
        ask = (
            '【用户问题】%s\n【问题类型】%s\n\n【统计文本（唯一数据源）】\n%s\n\n'
            '请仅输出对以上真实统计结果的解读与建议（200 字以内）：先直接回答问题并陈述关键数字，再给简短建议；'
            '不要重复整段统计文本，不要编造统计文本以外的信息。'
        ) % (question, intent, stats)
    payload = {
        'model': model,
        'temperature': 0.2,
        'messages': [
            {'role': 'system', 'content': AI_SYSTEM_PROMPT},
            {'role': 'user', 'content': ask},
        ],
    }
    req = urllib.request.Request(
        base + '/chat/completions',
        data=json.dumps(payload, ensure_ascii=False).encode('utf-8'),
        headers={'Content-Type': 'application/json', 'Authorization': 'Bearer ' + key},
        method='POST',
    )
    try:
        with urllib.request.urlopen(req, timeout=35) as resp:
            data = json.loads(resp.read().decode('utf-8'))
    except urllib.error.HTTPError as e:
        detail = ''
        try:
            raw = e.read().decode('utf-8', 'replace')
            try:
                err = json.loads(raw).get('error')
                if isinstance(err, dict):
                    detail = str(err.get('message') or err.get('code') or err.get('type') or '')
                elif err:
                    detail = str(err)
            except Exception:
                detail = raw
        except Exception:
            pass
        detail = ' '.join(detail.split())[:200]
        if key:
            detail = detail.replace(key, '[已隐藏]')
        msg = '大模型接口返回 HTTP %s' % e.code
        if e.code in (401, 403):
            msg += '（鉴权失败：请检查 AI_API_KEY 是否有效且没有多余的引号/空格，并确认它和 AI_BASE_URL 对应的服务商一致、AI_MODEL 可用）'
        if detail:
            msg += '；上游信息：' + detail
        return {'ok': False, 'error': msg}
    except Exception as e:
        return {'ok': False, 'error': '大模型接口调用失败：%s' % type(e).__name__}
    try:
        content = data['choices'][0]['message']['content'] or ''
    except Exception:
        return {'ok': False, 'error': '大模型返回格式异常'}
    content = content.strip()
    if not content:
        return {'ok': False, 'error': '大模型返回为空'}
    if mode == 'report':
        parsed = _extract_json_object(content)
        if not isinstance(parsed, dict):
            return {'ok': False, 'error': '大模型未按要求返回报告 JSON'}
        analysis = str(parsed.get('analysis', '')).strip()
        suggestions = str(parsed.get('suggestions', '')).strip()
        if not analysis or not suggestions:
            return {'ok': False, 'error': '大模型返回的报告内容不完整'}
        return {'ok': True, 'analysis': analysis, 'suggestions': suggestions, 'source': '大模型分析', 'model': model}
    return {'ok': True, 'text': content, 'source': '大模型分析', 'model': model}


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        url = urlsplit(self.path)
        args = {k: v[0] for k, v in parse_qs(url.query).items()}
        room = args.get('room', 'A203')
        scenario = args.get('scenario', 'normal')
        key = args.get('key', '')
        status = 200
        data = {'room': room, 'tasks': []}
        if url.path == '/health':
            data = {'status': 'ok'}
        elif url.path != '/api/tasks':
            status, data = 404, {'error': 'not found'}
        elif room not in ('A203', 'A204'):
            status, data = 400, {'error': 'unknown room'}
        else:
            # 让加载状态可观察；slow用于取消和页面离开实验。
            time.sleep(6 if scenario == 'slow' else 0.6)
            with lock:
                first_retry = key not in seen
                if scenario == 'retry':
                    seen.add(key)
            if scenario == 'error' or (scenario == 'retry' and first_retry):
                status, data = 500, {'error': '教学用服务器错误，请重试'}
            elif scenario == 'malformed':
                data = {'room': room, 'tasks': [{'id': 'broken'}]}
            elif scenario != 'empty':
                count = 8 if room == 'A203' else 2
                data['tasks'] = [dict(id=f'{room}-T{i+1:03}', deviceName=names[i],
                                      location=f'{room} 第{i+1}巡检点',
                                      status='已完成' if i % 3 == 0 else '待巡检') for i in range(count)]
        body = json.dumps(data, ensure_ascii=False).encode('utf-8')
        try:
            self.send_response(status)
            self.send_header('Content-Type', 'application/json; charset=utf-8')
            self.send_header('Content-Length', str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            result = 'sent'
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
            result = 'client_disconnected'
        print(json.dumps(dict(time=datetime.now(timezone.utc).isoformat(), room=room,
                              scenario=scenario, key=key, status=status, result=result), ensure_ascii=False), flush=True)

    def _send_json(self, status, data):
        """统一 JSON 响应；客户端提前断开时静默处理。"""
        body = json.dumps(data, ensure_ascii=False).encode('utf-8')
        try:
            self.send_response(status)
            self.send_header('Content-Type', 'application/json; charset=utf-8')
            self.send_header('Content-Length', str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
            pass

    def do_POST(self):
        """AI 分析：接收应用发来的结构化统计文本，转发给大模型做解释/总结/建议。"""
        url = urlsplit(self.path)
        if url.path != '/api/ai/analyze':
            self._send_json(404, {'ok': False, 'error': 'not found'})
            return
        try:
            length = int(self.headers.get('Content-Length', '0'))
        except ValueError:
            length = 0
        if length <= 0 or length > 20000:
            self._send_json(400, {'ok': False, 'error': '请求体为空或过大'})
            return
        try:
            body = json.loads(self.rfile.read(length).decode('utf-8'))
            if not isinstance(body, dict):
                raise ValueError('body must be object')
        except Exception:
            self._send_json(400, {'ok': False, 'error': '请求 JSON 无法解析'})
            return
        mode = 'report' if body.get('mode') == 'report' else 'chat'
        question = str(body.get('question', ''))[:300]
        intent = str(body.get('intent', ''))[:60]
        stats = str(body.get('stats', ''))[:8000]
        result = call_ai(mode, question, intent, stats)
        self._send_json(200, result)
        print(json.dumps(dict(
            time=datetime.now(timezone.utc).isoformat(), path=url.path, mode=mode,
            ok=bool(result.get('ok')), error=result.get('error'),
        ), ensure_ascii=False), flush=True)


def find_adb():
    """按常见位置查找 adb，找不到返回 None。"""
    candidates = [shutil.which('adb'), shutil.which('adb.exe')]
    for key in ('ANDROID_HOME', 'ANDROID_SDK_ROOT'):
        root = os.environ.get(key)
        if root:
            candidates.append(os.path.join(root, 'platform-tools', 'adb.exe' if os.name == 'nt' else 'adb'))
    local = os.environ.get('LOCALAPPDATA')
    if local:
        candidates.append(os.path.join(local, 'Android', 'Sdk', 'platform-tools', 'adb.exe'))
    home = os.environ.get('USERPROFILE') or os.environ.get('HOME')
    if home:
        candidates.append(os.path.join(home, 'AppData', 'Local', 'Android', 'Sdk', 'platform-tools', 'adb.exe'))
        candidates.append(os.path.join(home, 'Android', 'Sdk', 'platform-tools', 'adb'))
    for path in candidates:
        if path and os.path.isfile(path):
            return path
    return None


def adb_reverse_loop(adb, port):
    """后台保持已连接 USB 设备的 adb reverse；USB 重新插拔后转发失效会自动恢复。"""
    last = {}
    while True:
        try:
            listed = subprocess.run([adb, 'devices'], capture_output=True, text=True, timeout=5).stdout
            devices = []
            for line in listed.splitlines():
                parts = line.split()
                if len(parts) == 2 and parts[1] == 'device':
                    devices.append(parts[0])
            for serial in devices:
                done = subprocess.run(
                    [adb, '-s', serial, 'reverse', 'tcp:%d' % port, 'tcp:%d' % port],
                    capture_output=True, text=True, timeout=5,
                ).returncode == 0
                if last.get(serial) is None:
                    print('[adb reverse] %s: tcp:%d %s' % (serial, port, '已转发到电脑' if done else '转发失败'), flush=True)
                last[serial] = done
            for serial in list(last):
                if serial not in devices:
                    last.pop(serial, None)
        except Exception:
            pass
        time.sleep(2)


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--port', type=int, default=8765)
    parser.add_argument('--bind', default='127.0.0.1')
    parser.add_argument('--no-adb-reverse', action='store_true', help='不自动为 USB 真机执行 adb reverse')
    options = parser.parse_args()
    print(f'Teaching server http://{options.bind}:{options.port}', flush=True)
    if not options.no_adb_reverse:
        adb = find_adb()
        if adb:
            threading.Thread(target=adb_reverse_loop, args=(adb, options.port), daemon=True).start()
        else:
            print('未找到 adb，跳过自动 adb reverse；真机可手动执行 adb reverse tcp:%d tcp:%d' % (options.port, options.port), flush=True)
    ThreadingHTTPServer((options.bind, options.port), Handler).serve_forever()
