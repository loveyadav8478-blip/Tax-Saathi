"""Starts the built app on its own port and database, uses it like a person, and saves the evidence.

It never touches a running copy of the app: its own ports, its own PostgreSQL container, its own files.
Needs: Docker, Java 21, "pip install playwright" with Chromium, and a built jar (mvnw package).
Usage: python scripts/verify.py [EVIDENCE_FOLDER]
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.request

from playwright.sync_api import expect, sync_playwright

HERE = pathlib.Path(__file__).resolve().parent
PROJECT = HERE.parent
PDFS = PROJECT / "samples/synthetic/pdfs"
APP_PORT, DB_PORT, MODEL_PORT = 18080, 15433, 18434
DB_NAME = "verify-invoice-processor-db"
URL = f"http://localhost:{APP_PORT}"


def wait_for(check, what, seconds=90):
    end = time.time() + seconds
    while time.time() < end:
        try:
            if check():
                return
        except OSError:
            pass
        time.sleep(0.5)
    raise SystemExit(f"FAILED: waited {seconds} s for {what}")


def start(evidence, work, model_command=None):
    jars = list((PROJECT / "target").glob("*.jar"))
    if len(jars) != 1:
        raise SystemExit("FAILED: build the jar first, with mvnw package")
    subprocess.run(["docker", "rm", "-f", DB_NAME], capture_output=True)
    subprocess.run(["docker", "run", "-d", "--name", DB_NAME, "-p", f"127.0.0.1:{DB_PORT}:5432",
                    "-e", "POSTGRES_USER=invoices", "-e", "POSTGRES_PASSWORD=invoices", "postgres:17-alpine"],
                   check=True, capture_output=True)
    # PostgreSQL starts twice: first for its own setup, without TCP, then for real.
    wait_for(lambda: subprocess.run(["docker", "exec", DB_NAME, "pg_isready", "-h", "127.0.0.1", "-U", "invoices"],
                                    capture_output=True).returncode == 0, "PostgreSQL")
    model = subprocess.Popen([*(model_command or [sys.executable, str(HERE / "fake_model.py")]), str(MODEL_PORT)])
    env = dict(os.environ, DB_URL=f"jdbc:postgresql://127.0.0.1:{DB_PORT}/invoices", STORAGE_DIR=str(work / "files"),
               OLLAMA_URL=f"http://127.0.0.1:{MODEL_PORT}")
    log = open(evidence / "app.log", "w")
    app = subprocess.Popen(["java", "-jar", str(jars[0]), f"--server.port={APP_PORT}"], env=env, stdout=log,
                           stderr=log, cwd=work)
    wait_for(lambda: urllib.request.urlopen(URL + "/api/clients").status == 200, "the app")
    return app, model


def drive(evidence):
    shots = iter(range(1, 20))
    with sync_playwright() as playwright:
        browser = playwright.chromium.launch(args=["--no-proxy-server"])
        page = browser.new_context(viewport={"width": 1440, "height": 860}, accept_downloads=True).new_page()
        problems = []
        page.on("pageerror", lambda error: problems.append(str(error)))
        page.on("request", lambda request: None if request.url.startswith((URL, "data:", "blob:", "chrome"))
                else problems.append("outside request: " + request.url))
        page.on("dialog", lambda dialog: dialog.accept())

        def shot(name):
            page.screenshot(path=evidence / f"{next(shots)}-{name}.png")

        def step(text):
            print("ok  ", text)

        page.goto(URL)
        page.get_by_role("button", name="Add your first client").click()
        page.get_by_label("Client\u2019s name").fill("Demo Traders")
        page.get_by_label("GSTIN").fill("32AAAAA0000A1ZB")
        page.get_by_role("button", name="Add client").click()
        page.get_by_role("button", name="Open month").click()
        page.get_by_text("No invoices in this month yet").wait_for()
        step("start at the landing page, add a client and open a month")

        copy = evidence / "second-copy.pdf"
        copy.write_bytes((PDFS / "01-same-state.pdf").read_bytes() + b"% copy\n")
        page.set_input_files("input[type=file]", [PDFS / "01-same-state.pdf", copy,
                                                  PDFS / "02-other-state-mixed-rates.pdf", PDFS / "06-scan.pdf"])
        expect(page.locator(".status-NEEDS_REVIEW")).to_have_count(2, timeout=30000)
        expect(page.locator(".status-CLEAN")).to_have_count(1)
        expect(page.locator(".status-UNSUPPORTED")).to_have_count(1)
        shot("list")
        step("upload four files: one clean, two for review, one refused")

        page.get_by_role("button", name="Actions for second-copy.pdf").click()
        shot("menu")
        page.get_by_role("menuitem", name="Leave out").click()
        expect(page.locator(".status-LEFT_OUT")).to_have_count(1)
        step("leave out the second copy")

        page.locator("tr", has_text="01-same-state.pdf").get_by_role("link").click()
        expect(page.get_by_role("button", name="Approve")).to_be_disabled()
        shot("problems")
        page.locator("[id='lines[2].quantity']").fill("3")
        page.locator("[id='lines[2].hsnSac']").fill("8544")
        page.keyboard.press("Control+s")
        expect(page.get_by_text("Every check passes.").first).to_be_visible()
        shot("corrected")
        step("correct an item, and every check passes")

        page.keyboard.press("Control+Enter")
        expect(page.locator(".review-title p")).to_contain_text("02-other-state-mixed-rates.pdf")
        step("approve, and the next invoice opens")

        page.get_by_role("link", name="All invoices").click()
        with page.expect_download() as download:
            page.get_by_role("button", name="Export to Excel").click()
        download.value.save_as(evidence / "register.xlsx")
        expect(page.locator(".status-EXPORTED")).to_have_count(1)
        shot("exported")
        step("export to Excel, and the invoice is marked as exported")

        page.get_by_role("link", name="Tax Saathi").click()
        page.get_by_role("button", name="Open the books").click()
        expect(page.locator(".documents")).to_be_visible()
        step("the landing page leads back to the same month")
        browser.close()
        if problems:
            raise SystemExit("FAILED: " + "; ".join(problems))
        step("no script errors and no request to another computer")


def main():
    evidence = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else tempfile.mkdtemp(prefix="verify-")).resolve()
    evidence.mkdir(parents=True, exist_ok=True)
    work = pathlib.Path(tempfile.mkdtemp(prefix="verify-app-"))
    started = []
    try:
        started = start(evidence, work)
        drive(evidence)
        print("PASSED. Evidence:", evidence)
    finally:
        for process in started:
            process.terminate()
        for process in started:
            process.wait()
        subprocess.run(["docker", "rm", "-f", DB_NAME], capture_output=True)
        shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    main()
