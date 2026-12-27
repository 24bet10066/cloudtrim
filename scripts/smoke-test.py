"""Run against a disposable local CloudTrim database. Creates one demo workspace."""
import json
import secrets
from urllib.request import Request, urlopen
import os

base = f"http://127.0.0.1:{int(os.getenv('PORT', '8080'))}/api/"


def api(path, payload=None, token=None):
    headers = {'Content-Type': 'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    data = json.dumps(payload).encode() if payload is not None else None
    with urlopen(Request(base + path, data=data, headers=headers), timeout=15) as response:
        return json.load(response)


def check():
    slug = 'smoke-' + secrets.token_hex(6)
    credentials = dict(email=slug + '@example.invalid', password=secrets.token_urlsafe(24))
    created = api('auth/register', dict(**credentials, tenantName='Smoke test', tenantSlug=slug))
    for login in (credentials, dict(**credentials, tenantSlug=slug)):
        session = api('auth/login', login)
        assert session['tenantId'] == created['tenantId']
    token = session['accessToken']
    api('scan/demo', {}, token)
    findings = api('findings?status=OPEN', token=token)
    assert len(findings) >= 2
    for item, action, status in zip(findings, ['resolve', 'ignore'], ['RESOLVED', 'IGNORED']):
        path = 'findings/' + item['id']
        updated = api(path + '/' + action, {}, token)
        assert updated['status'] == status
        assert updated['resourceName'] == item['resourceName'] and item['resourceName']
        assert api(path, token=token)['status'] == status
    print('PASS: login, scoped login, resolve and ignore with persisted results')


if __name__ == '__main__':
    check()
