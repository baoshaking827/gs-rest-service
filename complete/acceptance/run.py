"""Run the locked questions against a private Spring Boot instance and local llama.cpp."""
import argparse
import hashlib
import json
import secrets
import math
import socket
import statistics
import subprocess
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from contextlib import contextmanager
from pathlib import Path

SUITE = Path(__file__).with_name("cases.json")
LOCAL_MODEL = "http://127.0.0.1:18410/v1"
LOCAL = urllib.request.build_opener(urllib.request.ProxyHandler({}))
APP = urllib.request.build_opener(urllib.request.ProxyHandler({}), urllib.request.HTTPCookieProcessor())



def digest(data):
    return hashlib.sha256(data).hexdigest()


def request(url, body=None, kind="application/json"):
    if isinstance(body, dict):
        body = json.dumps(body, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(url, data=body, headers={"Content-Type": kind})
    try:
        with (LOCAL if url.startswith(LOCAL_MODEL + "/") else APP).open(req, timeout=40) as r:
            return r.status, json.load(r)
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read())


def checked(url, *args):
    status, data = request(url, *args)
    if status not in (200, 201):
        raise RuntimeError(f"{status} {url}: {data}")
    return data


def find_papers(directory, papers, fetch):
    found = {}
    for p in papers:
        path = directory / (p["name"] + ".pdf")
        if not path.exists() and fetch:
            # Do not overwrite user files or silently accept a different paper revision.
            slug = p["arxiv"]
            for key in (slug, slug.split("v")[0]):
                try:
                    with urllib.request.urlopen("https://arxiv.org/pdf/" + key, timeout=50) as r:
                        pdf = r.read(12 * 1024 * 1024 + 1)
                except OSError as exc:
                    print(slug, exc)
                    continue
                if digest(pdf) == p["sha256"]:
                    directory.mkdir(exist_ok=True, parents=True)
                    with path.open("xb") as f:
                        f.write(pdf)
                    break
        if not path.is_file() or digest(path.read_bytes()) != p["sha256"]:
            raise ValueError(f"Missing paper or unexpected SHA-256: {path} ({p['arxiv']})")
        found[p["name"]] = path
    return found


@contextmanager
def application(jar):
    if "paper-local" not in {m["id"] for m in checked(LOCAL_MODEL + "/models")["data"]}:
        raise RuntimeError("Start the documented paper-local model before testing.")
    with tempfile.TemporaryDirectory(prefix="paper-test-") as folder:
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            port = sock.getsockname()[1]
        args = ["java", "-Djava.awt.headless=true", "-jar", str(jar.resolve()),
                "--server.address=127.0.0.1", f"--server.port={port}", "--spring.profiles.active=ai",
                "--spring.datasource.url=jdbc:h2:file:./bench;MODE=MySQL",
                "--spring.datasource.username=sa", "--spring.datasource.password=",
                "--chat.base-url=" + LOCAL_MODEL, "--OPENAI_API_KEY=local-test",
                "--OPENAI_MODEL=paper-local"]
        url = f"http://127.0.0.1:{port}/api/papers"
        with tempfile.TemporaryFile() as log:
            proc = subprocess.Popen(args, cwd=folder, stdout=log, stderr=subprocess.STDOUT,
                                    creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
            try:
                for _ in range(240):
                    if proc.poll() is not None:
                        log.seek(0)
                        raise RuntimeError(log.read().decode(errors="replace")[-2500:])
                    try:
                        csrf = checked(url.removesuffix("/papers") + "/auth/csrf")["token"]
                        APP.addheaders = [("X-CSRF-TOKEN", csrf)]
                        checked(url.removesuffix("/papers") + "/auth/register", {"username": "evaluation", "password": secrets.token_urlsafe(24)})
                        APP.addheaders = [("X-CSRF-TOKEN", checked(url.removesuffix("/papers") + "/auth/csrf")["token"])]
                        if checked(url) != []:
                            raise ValueError("The benchmark requires a new empty library.")
                        break
                    except OSError:
                        time.sleep(0.25)
                else:
                    raise TimeoutError("Application did not start in time.")
                yield url
            finally:
                if proc.poll() is None:
                    proc.terminate()
                    try:
                        proc.wait(timeout=12)
                    except subprocess.TimeoutExpired:
                        proc.kill()
                        proc.wait()


def upload(base, file):
    boundary = "----paperQA" + digest(file.name.encode())[:20]
    data = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{file.name}"'
            '\r\nContent-Type: application/pdf\r\n\r\n').encode()
    data += file.read_bytes() + f"\r\n--{boundary}--\r\n".encode()
    result = checked(base, data, "multipart/form-data; boundary=" + boundary)
    return result["paper"]["id"]


def probe(base, q, pid):
    params = urllib.parse.urlencode({"paperId": pid, "q": q["keywords"]})
    hits = checked(base + "/search?" + params)
    history = base + "/answers?paperId=" + pid
    before = checked(history)
    payload = {"question": q["question"], "keywords": q["keywords"], "paperId": pid, "useModel": True}
    start = time.perf_counter_ns()
    try:
        status, reply = request(base + "/ask", payload)
    except (OSError, ValueError) as exc:
        status, reply = 0, {"message": str(exc)}
    ms = round((time.perf_counter_ns() - start) / 1e6, 2)
    after = checked(history)
    entry = reply.get("entry") or {}
    c = entry.get("citation") or {}
    page = c.get("page")
    excerpt = c.get("excerpt")
    # Older jars expose only ranked windows. For new jars, verify against the entire file page,
    # since a comparison can legitimately extend beyond the search window.
    literal = bool(excerpt) and c.get("paperId") == pid and any(
        h["id"] == pid and h["page"] == page and excerpt in h["snippet"] for h in hits)
    if page and excerpt:
        code, data = request(f"{base}/{pid}/pages/{page}/text")
        if code != 404:
            literal = code == 200 and c.get("paperId") == pid and excerpt in data.get("text", "")
    saved = bool(entry) and after == [entry] + before
    valid = (status == 200 and reply.get("status") == "ok" and entry.get("mode") == "model"
             and entry.get("question") == q["question"] and bool(entry.get("answer"))
             and page in q["pages"] and literal and saved)
    declined = (status == 200 and reply.get("status") == "insufficient" and "证据不足" in reply.get("message", "")
                and reply.get("entry") is None and before == after)
    return dict(id=q["id"], rankedPages=[h["page"] for h in hits], http=status,
                status=reply.get("status"), message=reply.get("message"), elapsedMs=ms,
                answer=entry.get("answer"), page=page, excerpt=excerpt, literal=literal,
                saved=saved, structural=valid if q["pages"] else declined)


def summary(rows, cases):
    good = [(r, q) for r, q in zip(rows, cases) if q["pages"]]
    times = sorted(r["elapsedMs"] for r in rows)
    return dict(top1=sum(bool(set(r["rankedPages"][:1]) & set(q["pages"])) for r, q in good),
                top3=sum(bool(set(r["rankedPages"][:3]) & set(q["pages"])) for r, q in good),
                structural=sum(r["structural"] for r, _ in good),
                refusals=sum(r["structural"] for r, q in zip(rows, cases) if not q["pages"]),
                medianMs=round(statistics.median(times), 2), p95Ms=times[math.ceil(.95 * len(times)) - 1],
                slowest=max(rows, key=lambda r: r["elapsedMs"])["id"], maxMs=max(times),
                totalMs=round(sum(times), 2))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", type=Path, required=True)
    parser.add_argument("--papers", type=Path, required=True)
    parser.add_argument("--fetch", action="store_true", help="Download missing public samples from arXiv.")
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    if args.out.exists():
        parser.error("Choose a new output path to preserve previous runs.")
    raw = SUITE.read_bytes().replace(b"\r\n", b"\n")
    suite = json.loads(raw)
    files = find_papers(args.papers, suite["papers"], args.fetch)
    rows = []
    with application(args.jar) as base:
        ids = {name: upload(base, path) for name, path in files.items()}
        if any(ids[p["name"]] != p["sha256"] for p in suite["papers"]):
            raise RuntimeError("Uploaded file mismatch")
        warmup = checked(base + "/ask", {"paperId": ids["MobileNet"], "useModel": True,
                                       "question": "宽度乘子有什么作用？",
                                       "keywords": "width multiplier thin network uniformly"})
        if warmup["status"] != "ok":
            raise RuntimeError("Warm-up failed")
        for q in suite["cases"]:
            rows.append(probe(base, q, ids[q["paper"]]))
            print(q["id"], rows[-1]["http"], flush=True)
    result = dict(suiteHash=digest(raw), jar=args.jar.name, jarHash=digest(args.jar.read_bytes()),
                  summary=summary(rows, suite["cases"]), rows=rows)
    args.out.parent.mkdir(exist_ok=True, parents=True)
    with args.out.open("x", encoding="utf-8") as out:
        json.dump(result, out, ensure_ascii=False, indent=2)
    print(result["summary"])
    print("Structural checks only. Review the answers and sources before scoring.")


if __name__ == "__main__":
    main()
