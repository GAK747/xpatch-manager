import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

if hasattr(sys.stdout, 'reconfigure'):
    sys.stdout.reconfigure(encoding='utf-8', errors='replace')

API = 'https://api.telegram.org/bot{token}/{method}'
PARSE_MODE = 'MarkdownV2'
MAX_CAPTION = 1024
MAX_MESSAGE = 1500
MAX_RETRIES = 5
RESERVED = frozenset('_*[]()~`>#+-=|{}.!')


def truncate(text: str, limit: int) -> str:
    if len(text) <= limit:
        return text
    return text[:limit - 3] + '...'


def md(text: str) -> str:
    return ''.join('\\' + char if char in RESERVED else char for char in text)


def md_url(url: str) -> str:
    return url.replace('\\', '\\\\').replace(')', '\\)')


def build_text(
    message: str,
    author: str,
    commit_url: str,
    run_url: str,
    status: str,
    raw_limit: int = MAX_MESSAGE,
) -> str:
    body = truncate(message, raw_limit)
    quoted = '\n'.join('>' + md(line) if line else '>' for line in body.splitlines())
    if status != 'success':
        head = '*XPatch build failed*'
        tail = md('Check logs ') + '[' + md('here') + '](' + md_url(run_url) + ')'
    else:
        head = '*New push to GitHub\\!*'
        tail = md('See commit detail ') + '[' + md('here') + '](' + md_url(commit_url) + ')'
    return '\n'.join([head, quoted, '', md('by ' + author), tail])


def post_form(url: str, fields: dict) -> dict:
    req = urllib.request.Request(url, data=urllib.parse.urlencode(fields).encode(), method='POST')
    req.add_header('Content-Type', 'application/x-www-form-urlencoded')
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode('utf-8'))


def post_file(url: str, fields: dict, file_path: str) -> dict:
    boundary = '----telegram-boundary'
    body = bytearray()
    for name, value in fields.items():
        body += (
            f'--{boundary}\r\n'
            f'Content-Disposition: form-data; name="{name}"\r\n\r\n'
            f'{value}\r\n'
        ).encode('utf-8')
    body += (
        f'--{boundary}\r\n'
        f'Content-Disposition: form-data; name="document"; filename="{Path(file_path).name}"\r\n'
        'Content-Type: application/vnd.android.package-archive\r\n\r\n'
    ).encode('utf-8')
    body += Path(file_path).read_bytes() + b'\r\n'
    body += f'--{boundary}--\r\n'.encode('utf-8')
    req = urllib.request.Request(url, data=bytes(body), method='POST')
    req.add_header('Content-Type', f'multipart/form-data; boundary={boundary}')
    with urllib.request.urlopen(req, timeout=120) as resp:
        return json.loads(resp.read().decode('utf-8'))


def send(call, what: str) -> int:
    delay = 5
    for attempt in range(1, MAX_RETRIES + 1):
        try:
            resp = call()
            code = 0
        except urllib.error.HTTPError as error:
            code = error.code
            resp = {'ok': False, 'description': error.read().decode('utf-8', 'replace')[:300]}
        except Exception as error:
            code = 0
            resp = {'ok': False, 'description': str(error)}
        if resp.get('ok'):
            print(f'{what}成功')
            return 0
        print(f'{what}失败（第 {attempt}/{MAX_RETRIES} 次）：{resp}')
        if code and code != 429 and not 500 <= code < 600:
            print('不可重试的错误，终止')
            return 1
        if attempt < MAX_RETRIES:
            time.sleep(delay)
            delay *= 2
    return 1


def main() -> int:
    token = os.environ.get('BOT_TOKEN', '').strip()
    chat_id = os.environ.get('CHANNEL_ID', '').strip()
    if not chat_id:
        print('未配置 CHANNEL_ID，跳过通知')
        return 0
    if not token:
        raise SystemExit('已配置 CHANNEL_ID 但缺少 BOT_TOKEN')

    message = os.environ.get('COMMIT_MESSAGE', '').strip()
    sha = os.environ.get('COMMIT_SHA', '').strip()
    author = os.environ.get('COMMIT_AUTHOR', '').strip() or os.environ.get('COMMIT_ACTOR', 'unknown')
    status = os.environ.get('BUILD_STATUS', 'success')
    repo = os.environ.get('REPOSITORY_URL', '').rstrip('/')
    commit_url = os.environ.get('COMMIT_URL', '').strip() or f'{repo}/commit/{sha}'
    run_url = os.environ.get('RUN_URL', '').strip() or repo

    if not message:
        ref = os.environ.get('GIT_REF_NAME', '').strip()
        if ref.startswith('v'):
            message = f'Release {ref}'
        elif sha:
            message = f'Build for {sha}'
        else:
            message = 'Build'

    apk = os.environ.get('APK_PATH', '').strip()
    if apk and status == 'success':
        if not Path(apk).is_file():
            raise SystemExit('找不到要推送的 APK：' + apk)
        caption = build_text(message, author, commit_url, run_url, status, 600)
        if len(caption) > MAX_CAPTION:
            caption = build_text(message, author, commit_url, run_url, status, 200)
        return send(
            lambda: post_file(
                API.format(token=token, method='sendDocument'),
                {'chat_id': chat_id, 'parse_mode': PARSE_MODE, 'caption': caption},
                apk,
            ),
            'APK 推送',
        )

    text = build_text(message, author, commit_url, run_url, status)
    return send(
        lambda: post_form(
            API.format(token=token, method='sendMessage'),
            {'chat_id': chat_id, 'parse_mode': PARSE_MODE, 'text': text},
        ),
        '通知发送',
    )


if __name__ == '__main__':
    raise SystemExit(main())
