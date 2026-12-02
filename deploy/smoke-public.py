"""Real public HTTPS probes. Never prints cookies, OAuth state, tokens or API keys."""
import argparse
from http.cookiejar import CookieJar
import hashlib
from html import unescape
import json
from pathlib import Path
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
import zipfile


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--images", type=Path)
    parser.add_argument("--send-otp", action="store_true")
    args = parser.parse_args()
    base = "https://sannha.site"
    opener = urllib.request.build_opener(NoRedirect(), urllib.request.HTTPCookieProcessor(CookieJar()))

    def request(url, data=None, headers=None):
        req = urllib.request.Request(url, data=data, headers=headers or {})
        try:
            return opener.open(req, timeout=45)
        except urllib.error.HTTPError as reply:
            return reply

    for url, expected in (("http://sannha.site/health", base + "/health"), ("https://www.sannha.site/health?probe=1", base + "/health?probe=1")):
        with request(url) as reply:
            assert reply.status in (301, 308) and reply.headers["Location"] == expected, "HTTPS/canonical redirect mismatch"
    print("HTTPS and www canonical redirects: PASS")
    with request(base + "/health") as reply:
        assert reply.status == 200 and json.load(reply)["status"] == "UP", "Public health failed"
    with request(base + "/login") as reply:
        html = reply.read().decode("utf-8")
        assert reply.status == 200 and "/oauth2/authorization/google" in html and "/password/forgot" in html, "Login/Google links missing"
        cookies = reply.headers.get_all("Set-Cookie", [])
        assert any("Secure" in cookie and "HttpOnly" in cookie and "SameSite=Lax" in cookie for cookie in cookies), "Session cookie flags missing"
        csrf = re.search(r'<meta name="_csrf" content="([^"]+)"', html).group(1)
    print("Login, Google button, forgot-password link and HTTPS cookie flags: PASS")
    with request(base + "/oauth2/authorization/google") as reply:
        location = urllib.parse.urlsplit(reply.headers.get("Location", ""))
        query = urllib.parse.parse_qs(location.query)
        assert reply.status == 302 and location.hostname == "accounts.google.com", "Google redirect missing"
        assert query.get("redirect_uri") == [base + "/login/oauth2/code/google"], "Wrong public Google callback"
    print("Google redirect and exact HTTPS callback: PASS (provider login still needs user interaction)")
    for path in ("/owner", "/admin"):
        with request(base + path, headers={"Accept": "text/html"}) as reply:
            assert reply.status == 302 and urllib.parse.urlsplit(reply.headers.get("Location", "")).path == "/login", "Unauthenticated protected route exposed"
    with request(base + "/api/messages/events") as reply:
        assert reply.status in (401, 403), "Unauthenticated SSE exposed"
    print("Server-side anonymous access restrictions: PASS")
    with request(base + "/") as reply:
        html = reply.read().decode("utf-8")
        assert reply.status == 200, "Homepage failed"
        urls = set(re.findall(r'(/media/courts/[0-9]+/[a-fA-F0-9-]+\.(?:jpg|png|webp))', unescape(html)))
    checked = 0
    if args.images:
        with zipfile.ZipFile(args.images) as archive:
            originals = {"/media/" + item.filename: hashlib.sha256(archive.read(item)).hexdigest() for item in archive.infolist() if not item.is_dir()}
            for path in sorted(urls):
                if path not in originals:
                    continue
                with request(base + path) as reply:
                    assert reply.status == 200 and hashlib.sha256(reply.read()).hexdigest() == originals[path], "Public image bytes differ from original"
                checked += 1
        assert checked, "No original image could be verified"
    print("Original uploaded public images verified: " + str(checked))
    # Refresh CSRF token in the current session, never print its value.
    with request(base + "/login") as reply:
        csrf = re.search(r'<meta name="_csrf" content="([^"]+)"', reply.read().decode()).group(1)
    with request(base + "/api/assistant/status") as reply:
        status = json.load(reply)
        assert status["available"], "AI configuration unavailable"
    payload = json.dumps({"message": "Tìm sân cầu lông còn giờ trống tại Thủ Đức vào ngày mai."}, ensure_ascii=False).encode()
    with request(base + "/api/assistant/messages", payload, {"Content-Type": "application/json", "X-CSRF-TOKEN": csrf}) as reply:
        answer = json.load(reply)
        if reply.status != 200:
            print("GEMINI_REAL_CALL_FAILED HTTP=" + str(reply.status) + " code=" + str(answer.get("code", "unknown")))
            raise ValueError("Real Gemini chat failed")
        assert isinstance(answer.get("message"), str) and answer["message"], "AI answer missing"
    print("Real Gemini request through application, not status-only: PASS")
    if args.send_otp:
        data = urllib.parse.urlencode({"email": "nhut0868103349@gmail.com", "_csrf": csrf}).encode()
        with request(base + "/email/send", data, {"Content-Type": "application/x-www-form-urlencoded"}) as reply:
            assert reply.status == 302 and urllib.parse.urlsplit(reply.headers.get("Location", "")).path == "/email/verify", "OTP send request failed"
        print("Real OTP send requested for the user's system Gmail; confirm persisted send/inbox separately. No code printed.")


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print("PUBLIC_SMOKE_FAILED: " + type(error).__name__ + "; inspect the last completed check (sensitive response data hidden).", file=sys.stderr)
        sys.exit(1)
