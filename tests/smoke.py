"""End-to-end PWA check using a fresh browser profile and synthetic statements."""
import os
import secrets
from functools import partial
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from threading import Thread

from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parents[1]
DEMO = ROOT / "android" / "ejemplos"
LANGS = "en es pt fr de ru ar hi zh ja ko".split()


class QuietHandler(SimpleHTTPRequestHandler):
    def log_message(self, *args):
        pass


def load(page, account, card):
    with page.expect_file_chooser() as picker:
        page.evaluate("native.pick()")
    picker.value.set_files([DEMO / account, DEMO / card])
    page.select_option("#accountFile0", "0")
    page.select_option("#accountFile1", "1")
    return page.evaluate("() => {preflight(); return [plan.fresh.length,plan.dups,plan.paired]}")


def test(browser, url):
    context = browser.new_context(viewport={"width": 390, "height": 844})
    page = context.new_page()
    page.set_default_timeout(12000)
    errors = []
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.on("request", lambda r: errors.append(r.url) if not r.url.startswith(url) else None)
    page.goto(url)
    page.wait_for_selector("#pin")
    assert page.evaluate("LX.code") == "en"
    page.evaluate("navigator.serviceWorker.ready.then(() => true)")
    pin = f"{secrets.randbelow(10000):04d}"
    page.fill("#pin2", pin)
    page.fill("#pin", pin)
    page.click("#enter")
    page.wait_for_selector("#gate", state="hidden")
    for name, kind in [("Account", "Cuenta bancaria"), ("Card", "Tarjeta prepago")]:
        page.evaluate("accountForm()")
        page.fill("#accountName", name)
        page.select_option("#accountKind", value=kind)
        page.fill("#start", "0")
        page.evaluate("saveAccount(-1)")

    assert load(page, "Ejemplo_cuenta.csv", "Ejemplo_prepago.pdf") == [8, 0, 1]
    page.evaluate("importNow(); year=2026; period=12; savingsStart={cents:100000}; root('home')")
    assert page.evaluate("[stats().inc,stats().expense,stats().diff,savingsTotal().total]") == [
        1600, 67.50, 1282.50, 1250
    ]
    assert page.evaluate("[bal(0),bal(1),pend().length]") == [1202.50, 80, 1]
    # The portfolio build must work without a hosted service.
    page.evaluate("HH.directory(); HH.run('create')")
    assert "server/README.md" in page.inner_text("#shade")
    page.evaluate("closeSheet(); HH.run('exit')")
    assert page.evaluate("Object.keys(confirmedDetails).length === 0")
    original = page.evaluate("snapshot()")
    for code in LANGS:
        page.evaluate("root('more')")
        page.select_option("#screen .languagePicker", code)
        assert page.evaluate("LX.code") == code
        assert page.evaluate("document.documentElement.dir") == ("rtl" if code == "ar" else "ltr")
        assert page.evaluate("snapshot()") == original
    assert load(page, "Ejemplo_cuenta.xlsx", "Ejemplo_prepago.xlsx")[:2] == [0, 8]
    context.set_offline(True)
    page.reload()
    page.fill("#pin", pin)
    page.click("#enter")
    page.wait_for_selector("#gate", state="hidden")
    assert page.evaluate("[LX.code,events.length,savingsTotal().total]") == ["ko", 8, 1250]
    assert not errors, errors
    context.close()
    print("PASS: 4 files, 8 transactions, 1 top-up pair, 8 duplicates, 11 locales, offline reload")


if __name__ == "__main__":
    handler = partial(QuietHandler, directory=str(ROOT / "web"))
    with ThreadingHTTPServer(("127.0.0.1", 0), handler) as server:
        Thread(target=server.serve_forever, daemon=True).start()
        try:
            with sync_playwright() as pw:
                with pw.chromium.launch(executable_path=os.getenv("CHROMIUM_PATH")) as browser:
                    test(browser, f"http://127.0.0.1:{server.server_port}/")
        finally:
            server.shutdown()
