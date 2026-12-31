"""Run only in a disposable CI project. Creates test workspaces and restarts services."""
import csv
import io
import json
import os
import secrets
import subprocess
import time
from functools import lru_cache
from http.client import HTTPConnection
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen


compose = ['docker', 'compose', '-f', 'compose.vm.yml', '--profile', 'public']


@lru_cache(maxsize=2)
def gateway_port(target):
    address = subprocess.check_output(compose + ['port', 'gateway', str(target)], text=True).strip()
    host, port = address.rsplit(':', 1)
    assert host == '127.0.0.1' and 0 < int(port) <= 65535, address
    return int(port)


def https(path):
    return f'https://localhost:{gateway_port(443)}{path}'


def request(path, payload=None, token=None, content_type='application/json'):
    headers = {'Content-Type': content_type}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    data = json.dumps(payload).encode() if isinstance(payload, dict) else payload
    req = Request(https('/api/' + path), data=data, headers=headers)
    with urlopen(req, timeout=15) as res:
        return res.read().decode() if path.endswith('.csv') else json.load(res)


def health_status(response):
    body = json.load(response)
    # Boot may also name its health groups. Never expose their internals.
    assert not {'components', 'details'}.intersection(body), 'Public health exposes details'
    return body['status']


def ready():
    with urlopen(https('/actuator/health'), timeout=10) as res:
        return res.status == 200 and health_status(res) == 'UP'


def wait_for_app():
    last = 'not ready'
    for _ in range(60):
        try:
            if ready():
                return
            last = 'expected status UP'
        except (OSError, ValueError) as exc:
            last = str(exc)
        time.sleep(2)
    raise RuntimeError(f'Application did not become healthy: {last}')


def register():
    slug = 'test-' + secrets.token_hex(8)
    auth = dict(email=slug + '@example.invalid', tenantSlug=slug, password=secrets.token_urlsafe(32))
    request('auth/register', dict(**auth, tenantName='Integration check'))
    return auth


def expect_conflict(*args):
    try:
        request(*args)
    except HTTPError as exc:
        assert exc.code == 409, (args[0], exc.code)
    else:
        raise AssertionError('Sample and imported inventory were mixed')


def check_recovery(compose):
    # All databases and test accounts live in the disposable CI project.
    pg = compose + ['exec', '-T', 'postgres']
    backup = subprocess.check_output(pg + ['pg_dump', '-U', 'cloudtrim', '-Fc', 'cloudtrim'])
    subprocess.run(pg + ['createdb', '-U', 'cloudtrim', 'ct_restore'], check=True)
    subprocess.run(pg + ['pg_restore', '-U', 'cloudtrim', '-d', 'ct_restore', '--exit-on-error'],
                   input=backup, check=True)
    query = ('SELECT (SELECT count(*) FROM cloud_resources), count(*), '
             "count(*) FILTER (WHERE status = 'RESOLVED') FROM waste_findings")
    for name in ['cloudtrim', 'ct_restore']:
        counts = subprocess.check_output(pg + ['psql', '-U', 'cloudtrim', '-d', name, '-XAtc', query])
        assert counts.strip() == b'12|4|1', (name, counts)
    print('PASS independent PostgreSQL restore with 12 resources, 4 findings and 1 resolution')

    subprocess.run(compose + ['stop', 'postgres'], check=True)
    try:
        try:
            ready()
        except HTTPError as exc:
            assert exc.code == 503 and health_status(exc) == 'DOWN'
        else:
            raise AssertionError('Readiness must fail when PostgreSQL is offline')
        assert request('health')['status'] == 'UP'
    finally:
        subprocess.run(compose + ['start', 'postgres'], check=True)
    wait_for_app()
    print('PASS database outage returns 503, process remains live and readiness recovers')


def check_scheduled_scan(token, body, upload_type, read_log):
    current = request('findings?status=OPEN', token=token)
    assert len(current) == 3
    ignored = 'findings/' + current[0]['id'] + '/ignore'
    assert request(ignored, {}, token)['status'] == 'IGNORED'
    # Wait for two completed scans so at least one started after the review.
    marker = 'Daily waste scan tenants=1 failed=0 added=0 '
    before = read_log().count(marker)
    deadline = time.monotonic() + 30
    while read_log().count(marker) < before + 2:
        if time.monotonic() >= deadline:
            raise AssertionError('No two successful scheduled scans within 30s')
        time.sleep(1)
    assert len(request('findings', token=token)) == 4
    assert len(request('findings?status=OPEN', token=token)) == 2
    print('PASS scheduled scans preserve resolved and ignored findings')
    # The unchanged real-world problem is observed again in a fresh upload.
    assert request('scans/import-csv', body, token, upload_type)['findingsAdded'] == 2
    assert request('scans/import-csv', body, token, upload_type)['findingsAdded'] == 0
    assert len(request('findings?status=OPEN', token=token)) == 4
    print('PASS fresh inventory reopens two issues once, without duplicate open findings')


def verify():
    if os.getenv('GITHUB_ACTIONS') != 'true' or os.getenv('COMPOSE_PROJECT_NAME') != 'ctcheck':
        raise RuntimeError('Only run in the disposable CI project')
    wait_for_app()
    # Check the public redirect without following it into a different service on port 443.
    conn = HTTPConnection('127.0.0.1', gateway_port(80), timeout=10)
    try:
        conn.request('GET', '/', headers={'Host': 'localhost'})
        redirect = conn.getresponse()
        assert redirect.status == 308 and redirect.getheader('Location') == 'https://localhost/'
    finally:
        conn.close()
    with urlopen(https('/'), timeout=10) as res:
        assert res.status == 200 and b'<title>CloudTrim' in res.read()
    print('PASS HTTP redirect, trusted HTTPS and the web application')
    login = register()
    token = request('auth/login', login)['accessToken']
    data = Path('samples/aws-startup-export.csv').read_bytes()
    body = (b'--inventory\r\nContent-Disposition: form-data; name="file"; filename="aws.csv"\r\n'
            b'Content-Type: text/csv\r\n\r\n' + data + b'\r\n--inventory--\r\n')
    upload_type = 'multipart/form-data; boundary=inventory'
    result = request('scans/import-csv', body, token, upload_type)
    assert result['resourcesImported'] == 12 and result['findingsAdded'] == 4
    expect_conflict('scan/demo', {}, token)
    assert request('dashboard', token=token)['detectedMonthlyWasteUsd'] == 372.65
    findings = request('findings', token=token)
    assert len(findings) == 4
    print('PASS registration, login, CSV import, persisted inventory and cost calculations')
    target = 'findings/' + findings[0]['id']
    assert request(target + '/resolve', {}, token)['status'] == 'RESOLVED'
    other = request('auth/login', register())['accessToken']
    assert request('findings', token=other) == []
    print('PASS finding resolution and independent second workspace')
    check_recovery(compose)
    assert request(target, token=token)['status'] == 'RESOLVED'
    subprocess.run(compose + ['stop'], check=True)
    subprocess.run(compose + ['up', '-d', '--force-recreate', '--wait', '--wait-timeout', '180'], check=True)
    gateway_port.cache_clear()
    wait_for_app()
    fresh = request('auth/login', login)['accessToken']
    assert request(target, token=fresh)['status'] == 'RESOLVED'
    assert len(request('findings?status=OPEN', token=fresh)) == 3
    exported = list(csv.DictReader(io.StringIO(request('export/findings.csv', token=fresh))))
    assert len(exported) == 4 and sum(r['status'] == 'RESOLVED' for r in exported) == 1
    print('PASS database persistence across container replacement, fresh login and CSV export')
    check_scheduled_scan(fresh, body, upload_type, lambda: subprocess.check_output(
        compose + ['logs', '--no-color', 'app'], text=True))
    assert request('scan/demo', {}, other)['resourcesScanned'] == 35
    expect_conflict('scans/import-csv', body, other, upload_type)
    assert len(request('findings', token=fresh)) == 6
    print('PASS samples and imported inventory stay separate in both directions')


if __name__ == '__main__':
    verify()
