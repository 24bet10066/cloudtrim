"""Run only in a disposable CI project. Creates test workspaces and restarts services."""
import csv
import io
import json
import os
import secrets
import subprocess
import time
from pathlib import Path
from urllib.request import Request, urlopen


def request(path, payload=None, token=None, content_type='application/json'):
    headers = {'Content-Type': content_type}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    data = json.dumps(payload).encode() if isinstance(payload, dict) else payload
    req = Request('https://localhost/api/' + path, data=data, headers=headers)
    with urlopen(req, timeout=15) as res:
        return res.read().decode() if path.endswith('.csv') else json.load(res)


def wait_for_app():
    for _ in range(60):
        try:
            if request('health')['status'] == 'UP':
                return
        except (OSError, ValueError):
            pass
        time.sleep(2)
    raise RuntimeError('Application did not become healthy')


def register():
    slug = 'test-' + secrets.token_hex(8)
    auth = dict(email=slug + '@example.invalid', tenantSlug=slug, password=secrets.token_urlsafe(32))
    request('auth/register', dict(**auth, tenantName='Integration check'))
    return auth


def verify():
    if os.getenv('GITHUB_ACTIONS') != 'true' or os.getenv('COMPOSE_PROJECT_NAME') != 'ctcheck':
        raise RuntimeError('Only run in the disposable CI project')
    wait_for_app()
    with urlopen('http://localhost/', timeout=10) as res:
        assert res.url == 'https://localhost/' and b'<title>CloudTrim' in res.read()
    print('PASS HTTP redirect, trusted HTTPS and the web application')
    login = register()
    token = request('auth/login', login)['accessToken']
    data = Path('samples/aws-startup-export.csv').read_bytes()
    body = (b'--inventory\r\nContent-Disposition: form-data; name="file"; filename="aws.csv"\r\n'
            b'Content-Type: text/csv\r\n\r\n' + data + b'\r\n--inventory--\r\n')
    result = request('scans/import-csv', body, token, 'multipart/form-data; boundary=inventory')
    assert result['resourcesImported'] == 12 and result['findingsAdded'] == 4
    assert request('dashboard', token=token)['detectedMonthlyWasteUsd'] == 372.65
    findings = request('findings', token=token)
    assert len(findings) == 4
    print('PASS registration, login, CSV import, persisted inventory and cost calculations')
    target = 'findings/' + findings[0]['id']
    assert request(target + '/resolve', {}, token)['status'] == 'RESOLVED'
    other = request('auth/login', register())['accessToken']
    assert request('findings', token=other) == []
    print('PASS finding resolution and independent second workspace')
    compose = ['docker', 'compose', '-f', 'compose.vm.yml', '--profile', 'public']
    subprocess.run(compose + ['stop'], check=True)
    subprocess.run(compose + ['up', '-d', '--force-recreate', '--wait', '--wait-timeout', '180'], check=True)
    wait_for_app()
    fresh = request('auth/login', login)['accessToken']
    assert request(target, token=fresh)['status'] == 'RESOLVED'
    assert len(request('findings?status=OPEN', token=fresh)) == 3
    exported = list(csv.DictReader(io.StringIO(request('export/findings.csv', token=fresh))))
    assert len(exported) == 4 and sum(r['status'] == 'RESOLVED' for r in exported) == 1
    print('PASS database persistence across container replacement, fresh login and CSV export')


if __name__ == '__main__':
    verify()
