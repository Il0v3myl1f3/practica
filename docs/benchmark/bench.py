"""Masuratorile propriu-zise; pornit de bench.sh, cu aplicatia si baza deja sus.

Pentru fiecare scenariu: latenta (mediana si p95, in ms) si numarul de
interogari SQL per request, citit din pg_stat_statements. Datele sunt aceleasi
la fiecare rulare: 1000 de destinatari, 20 de trimiteri catre toti, 5 ciorne.
"""

import base64
import http.client
import json
import os
import statistics
import subprocess
import sys
import time

OUT = sys.argv[1]
conn = http.client.HTTPConnection("localhost", 8080, timeout=300)
token = None


def call(method, path, body=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = None if body is None else json.dumps(body)
    start = time.perf_counter()
    conn.request(method, path, body=data, headers=headers)
    resp = conn.getresponse()
    raw = resp.read()
    ms = (time.perf_counter() - start) * 1000
    if resp.status >= 300:
        sys.exit(f"{method} {path} -> {resp.status}: {raw[:300]!r}")
    return (json.loads(raw) if raw else None), ms


def sql_calls():
    # Interogarea aceasta se numara si ea o data, la urmatoarea citire: vezi measure().
    out = subprocess.run(
        ["docker", "exec", "notificari-bench", "psql", "-U", "notificariMud", "-d", "bench", "-tAc",
         "select coalesce(sum(calls),0) from pg_stat_statements s join pg_database d on d.oid = s.dbid where d.datname = 'bench'"],
        capture_output=True, text=True, check=True,
    ).stdout.strip()
    return int(out)


def measure(name, fn, n, warmup=0):
    for _ in range(warmup):
        fn()
    before = sql_calls()
    times = [fn()[1] for _ in range(n)]
    sql = (sql_calls() - before - 1) / n
    times.sort()
    p95 = times[min(len(times) - 1, int(round(0.95 * (len(times) - 1))))]
    row = (name, round(statistics.median(times), 1), round(p95, 1), round(sql, 1))
    print("%-24s median %8.1f ms   p95 %8.1f ms   sql/request %7.1f" % row, flush=True)
    return row


token = call("POST", "/api/authenticate", {"username": "admin", "password": "admin", "rememberMe": False})[0]["id_token"]
rows = []

people = [
    {
        "firstName": f"Prenume{i}",
        "lastName": f"Nume{i}",
        "email": f"dest{i}@exemplu.md",
        "group": f"Grup {i % 10}",
        "telegramChatId": str(100000000 + i) if i % 2 == 0 else None,
        "discordUserId": str(10**17 + i) if i % 4 == 0 else None,
    }
    for i in range(1000)
]
rows.append(measure("import_1000", lambda: call("POST", "/api/app/recipients/bulk", people), 1))

ids = [r["id"] for r in call("GET", "/api/app/recipients")[0]]
assert len(ids) == 1000, len(ids)

image = "data:image/png;base64," + base64.b64encode(os.urandom(50 * 1024)).decode()
send_body = {
    "message": {
        "subject": "Benchmark",
        "bodyHtml": "<p>Salut, {{prenume}}!</p>",
        "channels": ["EMAIL", "TELEGRAM"],
        "templateId": None,
        "attachments": [{"fileName": "imagine.png", "contentType": "image/png", "dataBase64": image}],
    },
    "recipientIds": ids,
    "channelOverrides": {},
}
rows.append(measure("send_1000", lambda: call("POST", "/api/app/messages/send", send_body), 20))
last_id = call("GET", "/api/app/messages")[0][0]["id"]

for i in range(5):
    call("POST", "/api/app/drafts", {"subject": f"Ciorna {i}", "bodyHtml": "<p>x</p>", "channels": ["EMAIL"], "templateId": None, "attachments": []})

for name, path in [
    ("GET overview", "/api/app/overview"),
    ("GET recipients", "/api/app/recipients"),
    ("GET groups", "/api/app/groups"),
    ("GET templates", "/api/app/templates"),
    ("GET messages", "/api/app/messages"),
    ("GET drafts", "/api/app/drafts"),
    ("GET message detail", f"/api/app/messages/{last_id}"),
    ("GET message status", f"/api/app/messages/{last_id}/status"),
]:
    rows.append(measure(name, lambda p=path: call("GET", p), 30, warmup=10))

with open(OUT, "w", encoding="utf-8") as f:
    f.write("scenariu,ms_median,ms_p95,sql_per_request\n")
    for r in rows:
        f.write(",".join(str(x) for x in r) + "\n")
print("scris:", OUT)
