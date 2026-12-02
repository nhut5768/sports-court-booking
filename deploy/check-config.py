"""Read `compose config --format json` from a pipe; output names/status only."""
import json
import re
import sys


def check(config):
    services = config["services"]
    app, mysql, caddy = (services[name] for name in ("app", "mysql", "caddy"))
    env, sql, proxy = app["environment"], mysql["environment"], caddy["environment"]
    provider = str(env.get("CHAT_PROVIDER", "gemini")).strip() or "gemini"
    if provider == "gemini":
        ai_required = ("GEMINI_API_KEY", "GEMINI_MODEL")
    elif provider == "openai-compatible":
        ai_required = ("CHAT_BASE_URL", "CHAT_MODEL", "CHAT_API_KEY")
        if not str(env.get("CHAT_BASE_URL", "")).startswith("https://"):
            raise ValueError("CHAT_BASE_URL must use HTTPS")
    else:
        raise ValueError("Unsupported CHAT_PROVIDER")
    required = ("GOOGLE_CLIENT_ID", "GOOGLE_CLIENT_SECRET", "SPRING_MAIL_PASSWORD") + ai_required
    missing = [key for key in required if not str(env.get(key, "")).strip()]
    if not proxy.get("ACME_EMAIL") or "@" not in proxy["ACME_EMAIL"]:
        missing.append("ACME_EMAIL")
    if missing:
        raise ValueError("Missing configuration: " + ", ".join(missing))
    if any(len(str(sql.get(key, ""))) < 24 for key in ("MYSQL_PASSWORD", "MYSQL_ROOT_PASSWORD")):
        raise ValueError("Database passwords must each have at least 24 characters")
    if sql["MYSQL_PASSWORD"] == sql["MYSQL_ROOT_PASSWORD"]:
        raise ValueError("Use different application/root database passwords")
    if proxy["SITE_HOST"] != "sannha.site" or proxy["WWW_HOST"] != "www.sannha.site":
        raise ValueError("Unexpected deployment hostnames")
    if env["SPRING_PROFILES_ACTIVE"] != "prod,mysql,hosting" or env["DB_USERNAME"] != "court_app":
        raise ValueError("Unexpected production profile/database user")
    if env["APP_STORAGE_MODE"] != "database" or env["UPLOAD_DIR"] != "/data/uploads":
        raise ValueError("Historical filesystem/BLOB storage must both be preserved")
    for key in ("APP_DEMO_SEED", "APP_ADMIN_BOOTSTRAP", "APP_OWNER_CREATE"):
        if str(env[key]).lower() != "false":
            raise ValueError("Online automatic account/sample creation is forbidden")
    if str(env["SERVER_SERVLET_SESSION_COOKIE_SECURE"]).lower() != "true":
        raise ValueError("HTTPS session cookie must be Secure")
    if app.get("ports") or mysql.get("ports") or not config["networks"]["backend"].get("internal"):
        raise ValueError("App/MySQL must not publish host ports")
    if env["SPRING_MAIL_HOST"] != "smtp.gmail.com" or str(env["SPRING_MAIL_PORT"]) != "587" or env["SPRING_MAIL_USERNAME"] != "nhut0868103349@gmail.com":
        raise ValueError("SMTP does not match the existing Gmail OTP sender")
    for key in ("SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH", "SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE", "SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_REQUIRED"):
        if str(env[key]).lower() != "true":
            raise ValueError("SMTP AUTH and required STARTTLS must be enabled")
    for key in ("mysql_data", "uploads"):
        if not re.fullmatch(r"sannha_[a-z][a-z0-9_-]{0,31}_(mysql|uploads)", config["volumes"][key]["name"]):
            raise ValueError("Invalid dataset volume name")


if __name__ == "__main__":
    try:
        check(json.load(sys.stdin))
        print("Production configuration valid; required credentials present (values hidden).")
    except (ValueError, KeyError, TypeError) as error:
        print("Preflight failed: " + str(error), file=sys.stderr)
        sys.exit(1)
