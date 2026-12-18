"""Creates the demo data in samples/demo: PDFs, a database dump, and three more PDFs to upload by hand.

Every business, GSTIN, address and amount is invented. A PAN never holds the number 0000, so none of
these GSTINs can belong to anyone.

The real app reads, checks and stores every invoice. Only the model is replaced: the answers come from
this script, so the run needs no GPU. Some answers and some invoices are wrong on purpose.

Needs the built jar, Docker, and: pip install reportlab pymupdf playwright
Usage: python3 samples/generate_demo.py
"""

import http.server
import json
import pathlib
import random
import shutil
import subprocess
import sys
import tempfile
import threading
import time
from datetime import date
from decimal import Decimal, ROUND_HALF_UP

import pymupdf
from playwright.sync_api import sync_playwright

SAMPLES = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(SAMPLES))
sys.path.insert(0, str(SAMPLES.parent / "scripts"))
sys.dont_write_bytecode = True
import verify
from generate_samples import add_up, build_lines, format_indian, make_gstin, round_money

OUTPUT = SAMPLES / "demo"
STATES = {"27": "Maharashtra", "29": "Karnataka", "32": "Kerala", "33": "Tamil Nadu", "36": "Telangana"}


def invented_gstin(state, letter):
    return make_gstin(state + letter * 5 + "0000" + letter + "1Z")


# name, address, GSTIN, layout, accent colour, invoice number pattern, items (name, HSN, price, GST %)
SUPPLIERS = {
    "backwater": ("Backwater Electricals", "14 Canal Road, Alappuzha, Kerala 688001", invented_gstin("32", "B"), "boxed", "#1d4e89", "BWE/26-27/{}", [
        ("LED panel light, 40 W", "9405", "1285.00", "18"), ("Copper wire, 2.5 sq mm, 90 m", "8544", "2140.00", "18"),
        ("MCB distribution box, 8 way", "8537", "1675.50", "18"), ("Ceiling fan, 1200 mm", "8414", "2390.00", "18")]),
    "nilgiri": ("Nilgiri Paper Mart", "3 Lake View Street, Udhagamandalam, Tamil Nadu 643001", invented_gstin("33", "C"), "modern", "#2f6b4f", "NPM-{}", [
        ("A4 copier paper, 75 gsm, box of 10", "4802", "1980.00", "18"), ("Corrugated carton, 18 x 12 x 12", "4819", "42.50", "5"),
        ("Packing tape, 48 mm, pack of 6", "3919", "265.00", "18"), ("Bubble wrap roll, 50 m", "3921", "890.00", "18")]),
    "deccan": ("Deccan Office Systems", "221 Residency Road, Bengaluru, Karnataka 560025", invented_gstin("29", "D"), "modern", "#7b3f00", "DOS/2026/{}", [
        ("Office chair, mesh back", "9401", "6850.00", "18"), ("Height adjustable desk, 1.4 m", "9403", "18400.00", "18"),
        ("Steel filing cabinet, 4 drawer", "9403", "9250.00", "18")]),
    "harbour": ("Harbour Logistics", "Shed 7, Port Road, Kochi, Kerala 682003", invented_gstin("32", "E"), "plain", "#333333", "HL{}", [
        ("Goods transport, Kochi to Thrissur", "9965", "7400.00", "18"), ("Warehouse handling, per pallet", "9967", "185.00", "18")]),
    "lotus": ("Blue Lotus Cleaning Supplies", "88 Market Road, Thrissur, Kerala 680001", invented_gstin("32", "F"), "letter", "#22577a", "BL-{}", [
        ("Floor cleaner, 5 litre", "3402", "465.00", "18"), ("Microfibre mop set", "9603", "720.00", "5"),
        ("Garbage bags, large, pack of 30", "3923", "148.00", "18"), ("Hand wash refill, 5 litre", "3401", "610.00", "5")]),
    "ghats": ("Western Ghats Printers", "5 Press Lane, Palakkad, Kerala 678001", invented_gstin("32", "G"), "letter", "#6d2e46", "WGP/{}", [
        ("Bill books, 100 leaves, set of 20", "4820", "1460.00", "18"), ("Shop signboard, 8 x 3 ft", "9405", "8750.00", "18"),
        ("Product labels, roll of 1,000", "4821", "540.00", "18")]),
    "telecom": ("Orbit Telecom Services", "Level 2, Tech Street, Hyderabad, Telangana 500081", invented_gstin("36", "H"), "plain", "#1b1b3a", "OTS26{}", [
        ("Broadband, 200 Mbps, one month", "9984", "1499.00", "18"), ("Static IP address, one month", "9984", "250.00", "18")]),
    "steel": ("Konkan Steel Traders", "Plot 41, Industrial Estate, Panvel, Maharashtra 410206", invented_gstin("27", "J"), "boxed", "#4a4e69", "KST/{}/26", [
        ("Slotted angle rack, 6 ft", "7308", "3150.00", "18"), ("MS square tube, 25 mm, 6 m", "7306", "1120.00", "18"),
        ("Steel shelf panel", "7326", "685.00", "18")]),
    "tools": ("Thrissur Tools and Hardware", "19 Round South, Thrissur, Kerala 680001", invented_gstin("32", "K"), "boxed", "#8a5a00", "TTH-{}", [
        ("Cordless drill, 18 V", "8467", "5400.00", "18"), ("Wall plugs and screws, box", "7318", "96.00", "18"),
        ("Aluminium ladder, 8 step", "7616", "4275.00", "18")]),
    "pantry": ("Green Valley Pantry", "60 Hill Road, Munnar, Kerala 685612", invented_gstin("32", "L"), "letter", "#386641", "GVP/{}", [
        ("Tea, 1 kg", "0902", "520.00", "5"), ("Filter coffee powder, 1 kg", "0901", "780.00", "5"),
        ("Cane sugar, 5 kg", "1701", "245.00", "5")]),
}

CLIENTS = [
    ("Malabar Home Needs", invented_gstin("32", "A"), "Mavoor Road, Kozhikode, Kerala 673004"),
    ("Periyar Book House", invented_gstin("32", "M"), "Broadway, Kochi, Kerala 682031"),
    ("Silverline Opticals", invented_gstin("32", "N"), "MG Road, Thiruvananthapuram, Kerala 695001"),
    ("Coastal Fresh Foods", invented_gstin("32", "P"), "Beach Road, Kollam, Kerala 691001"),
    ("Meridian Print Works", invented_gstin("29", "Q"), "Infantry Road, Bengaluru, Karnataka 560001"),
    ("Nila Furniture Mart", invented_gstin("32", "R"), "Station Road, Shoranur, Kerala 679121"),
]

# client, month, what is done with the clean invoices, invoices (supplier, day, problem)
MONTHS = [
    (0, "2026-12", "approve most", [
        ("backwater", 1, None), ("nilgiri", 2, None), ("lotus", 3, None), ("deccan", 4, "misread"), ("harbour", 5, None),
        ("tools", 7, "arithmetic"), ("pantry", 7, None), ("steel", 8, None), ("telecom", 9, "other buyer"), ("ghats", 10, None),
        ("backwater", 11, None), ("lotus", 12, "duplicate"), ("nilgiri", 14, "wrong tax"), ("steel", 15, None),
        ("ghats", 16, "scan"), ("tools", 16, "credit note"), ("pantry", 17, None)]),
    (0, "2026-11", "export", [
        ("backwater", 3, None), ("deccan", 5, None), ("lotus", 8, None), ("harbour", 11, None), ("ghats", 14, None),
        ("steel", 19, None), ("pantry", 22, None), ("telecom", 27, None)]),
    (1, "2026-12", "approve most", [
        ("nilgiri", 2, None), ("ghats", 6, None), ("telecom", 9, None), ("harbour", 13, "misread"), ("lotus", 15, None)]),
    (2, "2026-12", "leave", [("deccan", 3, None), ("backwater", 8, None), ("telecom", 9, None), ("lotus", 12, None)]),
    (3, "2026-12", "approve most", [
        ("harbour", 1, None), ("harbour", 8, None), ("nilgiri", 9, None), ("lotus", 10, "arithmetic"), ("harbour", 15, None)]),
    (4, "2026-12", "approve most", [("nilgiri", 4, None), ("deccan", 9, None), ("steel", 12, None)]),
    (5, "2026-12", "leave", [("steel", 2, None), ("tools", 5, None), ("harbour", 11, None), ("ghats", 16, None)]),
]

# For trying the real model by hand, on the first client.
TO_UPLOAD = [("backwater", 17, None), ("deccan", 17, None), ("lotus", 17, "arithmetic")]

BASE_STYLE = """
@page { size: A4; margin: 0 }
* { box-sizing: border-box }
body { margin: 0; padding: 44px 48px; font-size: 12.5px; line-height: 1.45; color: #1c1c1c }
table { width: 100%; border-collapse: collapse }
th, td { padding: 7px 8px; text-align: left; vertical-align: top }
.n { text-align: right; white-space: nowrap }
h1 { margin: 0 }
.two { display: flex; justify-content: space-between; gap: 40px }
.totals { width: 46%; margin: 18px 0 0 auto }
.foot { margin-top: 36px; font-size: 11px; color: #666 }
"""
LAYOUT_STYLES = {
    "boxed": """body { font-family: 'DejaVu Sans'; font-size: 11px } h1 { font-size: 17px; text-align: center; margin-bottom: 14px }
        .two { border: 1px solid #222; padding: 12px; margin-bottom: 0 } .two + .two { border-top: 0 }
        .items th, .items td { border: 1px solid #222 } .items th { background: #e9edf2 } .items { margin-top: 14px }
        .totals td { border: 1px solid #222 } .grand { font-weight: bold }""",
    "modern": """body { font-family: Inter } .top { background: ACCENT; color: #fff; margin: -44px -48px 28px; padding: 34px 48px }
        h1 { font-size: 25px } .items { margin-top: 26px } .items th { color: ACCENT; border-bottom: 2px solid ACCENT }
        .items td { border-bottom: 1px solid #ddd } .grand td { border-top: 2px solid ACCENT; font-weight: 700; font-size: 15px }""",
    "plain": """body { font-family: 'FreeMono'; font-size: 12px; font-weight: bold } h1 { font-size: 16px; border-bottom: 1px dashed #333; padding-bottom: 8px; margin-bottom: 14px }
        .items { margin-top: 18px } .items th { border-top: 1px dashed #333; border-bottom: 1px dashed #333 }
        .grand td { border-top: 1px dashed #333; border-bottom: 1px dashed #333 } """,
    "letter": """body { font-family: Gelasio; font-size: 13.5px } h1 { font-size: 22px; color: ACCENT; margin: 18px 0 14px }
        .top { border-bottom: 3px solid ACCENT; padding-bottom: 14px } .items { margin-top: 22px }
        .items th { background: ACCENT; color: #fff } .items tr:nth-child(even) td { background: #f6f3ee }
        .grand td { font-weight: bold; border-top: 2px solid ACCENT }""",
}


def build_invoice(randomness, supplier_key, client, month, day, problem, serial):
    """Returns the printed invoice and what the stand-in model answers about it."""
    name, address, gstin, layout, accent, pattern, catalogue = SUPPLIERS[supplier_key]
    client_name, client_gstin, client_address = client
    inter_state = gstin[:2] != client_gstin[:2]
    if problem == "wrong tax":
        inter_state = not inter_state
    chosen = randomness.sample(catalogue, randomness.randint(1, min(4, len(catalogue))) if problem is None else 2)
    items = []
    for description, hsn, price, rate in chosen:
        limit = 6 if Decimal(price) > 3000 else 40 if Decimal(price) < 300 else 14
        items.append((description, hsn, str(randomness.randint(2, limit)), price, rate))
    lines = build_lines(items, inter_state)
    if problem == "arithmetic":
        # The supplier changed the quantity and forgot the value.
        lines[1]["quantity"] += 2
    exact = add_up(lines, "taxableValue") + add_up(lines, "cgst") + add_up(lines, "sgst") + add_up(lines, "igst")
    total = exact
    if layout in ("boxed", "modern"):
        total = round_money(exact.quantize(Decimal("1"), rounding=ROUND_HALF_UP))
    buyer_name, buyer_gstin, buyer_address = client
    if problem == "other buyer":
        buyer_name, buyer_gstin, buyer_address = CLIENTS[1]
    year, month_number = month.split("-")
    issued = date(int(year), int(month_number), day)
    printed_date = issued.strftime("%d-%b-%Y" if layout in ("modern", "letter") else "%d/%m/%Y")
    invoice = {
        "title": "Credit note" if problem == "credit note" else "Tax invoice",
        "supplier": name, "address": address, "gstin": gstin, "layout": layout, "accent": accent,
        "number": pattern.format(serial), "date": printed_date, "place": STATES[client_gstin[:2]] + " (" + client_gstin[:2] + ")",
        "buyer": buyer_name, "buyer_gstin": buyer_gstin, "buyer_address": buyer_address,
        "inter_state": inter_state, "lines": lines, "round_off": total - exact, "total": total,
    }
    return invoice, build_answer(invoice, problem)


def build_answer(invoice, problem):
    def money(value):
        return format_indian(value) if value else ""

    lines = invoice["lines"]
    header = {
        "a_supplierName": invoice["supplier"], "b_supplierGstin": invoice["gstin"], "c_buyerGstin": invoice["buyer_gstin"],
        "d_invoiceNumber": invoice["number"], "e_invoiceDate": invoice["date"], "f_placeOfSupply": invoice["place"],
        "g_taxableValue": money(add_up(lines, "taxableValue")), "h_cgst": money(add_up(lines, "cgst")),
        "i_sgst": money(add_up(lines, "sgst")), "j_igst": money(add_up(lines, "igst")), "k_cess": "",
        "l_roundOff": money(invoice["round_off"]), "m_total": format_indian(invoice["total"]),
    }
    items = []
    for line in lines:
        items.append({
            "a_description": line["description"], "b_hsn": line["hsnSac"], "c_quantity": str(line["quantity"]),
            "d_rate": format_indian(line["rate"]), "e_taxableValue": format_indian(line["taxableValue"]),
            "f_gstRate": str(line["gstRate"]), "g_cgst": money(line["cgst"]), "h_sgst": money(line["sgst"]),
            "i_igst": money(line["igst"]),
        })
    if problem == "misread":
        items[0]["c_quantity"] = str(int(items[0]["c_quantity"]) * 10)
    return {"header": header, "lines": items}


def html_of(invoice):
    taxes = ["igst"] if invoice["inter_state"] else ["cgst", "sgst"]
    rows = ""
    for index, line in enumerate(invoice["lines"], start=1):
        rows += f"<tr><td>{index}</td><td>{line['description']}</td><td>{line['hsnSac']}</td><td class=n>{line['quantity']}</td>"
        rows += f"<td class=n>{format_indian(line['rate'])}</td><td class=n>{format_indian(line['taxableValue'])}</td><td class=n>{line['gstRate']}</td>"
        for tax in taxes:
            rows += f"<td class=n>{format_indian(line[tax])}</td>"
        rows += "</tr>"
    totals = f"<tr><td>Taxable value</td><td class=n>{format_indian(add_up(invoice['lines'], 'taxableValue'))}</td></tr>"
    for tax in taxes:
        totals += f"<tr><td>{tax.upper()}</td><td class=n>{format_indian(add_up(invoice['lines'], tax))}</td></tr>"
    if invoice["round_off"]:
        totals += f"<tr><td>Round off</td><td class=n>{format_indian(invoice['round_off'])}</td></tr>"
    totals += f"<tr class=grand><td>Grand total</td><td class=n>Rs. {format_indian(invoice['total'])}</td></tr>"
    tax_heads = "".join(f"<th class=n>{tax.upper()}</th>" for tax in taxes)
    style = BASE_STYLE + LAYOUT_STYLES[invoice["layout"]].replace("ACCENT", invoice["accent"])
    supplier = f"<b>{invoice['supplier']}</b><br>{invoice['address']}<br>GSTIN: {invoice['gstin']}"
    details = f"Invoice No: {invoice['number']}<br>Invoice date: {invoice['date']}<br>Place of supply: {invoice['place']}<br>Reverse charge: No"
    buyer = f"<b>Bill to</b><br>{invoice['buyer']}<br>{invoice['buyer_address']}<br>GSTIN: {invoice['buyer_gstin']}"
    if invoice["layout"] in ("modern", "letter"):
        head = f"<div class=top><div class=two><div>{supplier}</div></div></div><h1>{invoice['title']}</h1><br><div class=two><div>{buyer}</div><div>{details}</div></div>"
    else:
        head = f"<h1>{invoice['title']}</h1><div class=two><div>{supplier}</div><div>{details}</div></div><div class=two><div>{buyer}</div></div>"
    return f"""<!doctype html><meta charset=utf-8><title>{invoice['number']}</title><style>{style}</style>{head}
        <table class=items><tr><th>#</th><th>Description</th><th>HSN/SAC</th><th class=n>Qty</th><th class=n>Rate</th>
        <th class=n>Taxable value</th><th class=n>GST %</th>{tax_heads}</tr>{rows}</table>
        <table class=totals>{totals}</table>
        <p class=foot>Made-up sample, not a real invoice. Every name and number is invented.</p>"""


def print_pdf(page, invoice, path, problem):
    page.set_content(html_of(invoice))
    page.evaluate("document.fonts.ready")
    path.write_bytes(page.pdf(prefer_css_page_size=True, print_background=True))
    if problem == "scan":
        picture = pymupdf.open(path)[0].get_pixmap(dpi=110).tobytes("jpeg")
        scan = pymupdf.open()
        sheet = scan.new_page(width=595, height=842)
        sheet.insert_image(sheet.rect, stream=picture)
        path.write_bytes(scan.tobytes())


def filename_of(invoice):
    number = invoice["number"].replace("/", "-")
    return invoice["supplier"].split()[0].lower() + "-" + number + ".pdf"


def serve_answers(answers, port):
    """Speaks like Ollama and answers from the script."""
    class Handler(http.server.BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def log_message(self, *arguments):
            pass

        def reply(self, body):
            content = json.dumps(body).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(content)))
            self.end_headers()
            self.wfile.write(content)

        def do_GET(self):
            self.reply({"models": []})

        def do_POST(self):
            if self.headers["Content-Length"]:
                content = self.rfile.read(int(self.headers["Content-Length"]))
            else:
                content = b""
                size = int(self.rfile.readline(), 16)
                while size > 0:
                    content += self.rfile.read(size)
                    self.rfile.readline()
                    size = int(self.rfile.readline(), 16)
                self.rfile.readline()
            question = json.loads(content)
            text = " ".join(message["content"] for message in question["messages"])
            answer = next(answers[number] for number in answers if number in text)
            wants_lines = "a_lines" in question["format"]["properties"]
            reply = {"a_lines": answer["lines"]} if wants_lines else answer["header"]
            self.reply({"model": "sample-answers", "created_at": "2026-12-18T00:00:00Z", "done": True,
                        "done_reason": "stop", "message": {"role": "assistant", "content": json.dumps(reply)}})

    server = http.server.ThreadingHTTPServer(("127.0.0.1", port), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()


def check(response):
    if not response.ok:
        raise SystemExit(f"FAILED: {response.url} {response.status} {response.text()}")
    return response.json() if "json" in response.headers.get("content-type", "") else None


def settle(api, documents_url, files):
    """Uploads the files and waits until the app has read them."""
    for file in files:
        check(api.post(documents_url, multipart={"files": {"name": file.name, "mimeType": "application/pdf", "buffer": file.read_bytes()}}))
    while True:
        documents = check(api.get(documents_url))
        if all(document["status"] not in ("UPLOADED", "QUEUED", "EXTRACTING") for document in documents):
            return documents
        time.sleep(0.3)


def fill(playwright, work):
    randomness = random.Random(26)
    answers = {}
    serve_answers(answers, verify.MODEL_PORT)
    page = playwright.chromium.launch().new_page()
    api = playwright.request.new_context(base_url=verify.URL)
    client_ids = []
    for name, gstin, _ in CLIENTS:
        client_ids.append(check(api.post("/api/clients", data={"name": name, "gstin": gstin}))["id"])
    serial = 418
    for client_index, month, finish, plans in sorted(MONTHS, key=lambda plan: plan[1]):
        base = f"/api/clients/{client_ids[client_index]}"
        period = check(api.post(base + "/periods", data={"period": month}))["id"]
        files = []
        last_of_supplier = {}
        for supplier, day, problem in plans:
            serial += randomness.randint(3, 19)
            if problem == "duplicate":
                # The same invoice, sent a second time.
                invoice = last_of_supplier[supplier]
                path = work / filename_of(invoice).replace(".pdf", "-copy.pdf")
                print_pdf(page, {**invoice, "title": "Tax invoice (second copy)"}, path, None)
            else:
                invoice, answer = build_invoice(randomness, supplier, CLIENTS[client_index], month, day, problem, serial)
                answers[invoice["number"]] = answer
                path = work / filename_of(invoice)
                print_pdf(page, invoice, path, problem)
            last_of_supplier[supplier] = invoice
            files.append(path)
        documents_url = f"{base}/periods/{period}/documents"
        documents = settle(api, documents_url, files)
        wrong_plan = [(plan, document["status"], document["lastError"]) for plan, document in zip(plans, documents)
                      if (plan[2] is None) != (document["status"] == "CLEAN")]
        if wrong_plan:
            raise SystemExit(f"FAILED: {CLIENTS[client_index][0]} {month}: {wrong_plan}")
        clean = [document for document in documents if document["status"] == "CLEAN"]
        if finish == "approve most":
            clean = clean[: len(clean) * 2 // 3]
        if finish != "leave":
            for document in clean:
                view = check(api.get(f"{base}/invoices/{document['invoiceId']}"))
                check(api.post(f"{base}/invoices/{document['invoiceId']}/approve", data={"version": view["invoice"]["version"]}))
        if finish == "export":
            check(api.post(f"{base}/periods/{period}/export.xlsx"))
        print("ok  ", CLIENTS[client_index][0], month, len(documents), "invoices")
    folder = OUTPUT / "to-upload"
    folder.mkdir()
    for supplier, day, problem in TO_UPLOAD:
        serial += 7
        invoice, _ = build_invoice(randomness, supplier, CLIENTS[0], "2026-12", day, problem, serial)
        print_pdf(page, invoice, folder / filename_of(invoice), problem)


def main():
    shutil.rmtree(OUTPUT, ignore_errors=True)
    OUTPUT.mkdir()
    evidence = pathlib.Path(tempfile.mkdtemp(prefix="demo-log-"))
    work = pathlib.Path(tempfile.mkdtemp(prefix="demo-"))
    # This script answers for the model, so the process that verify.py would start only has to exist.
    app, idle = verify.start(evidence, work, [sys.executable, "-c", "import time; time.sleep(3600)"])
    try:
        with sync_playwright() as playwright:
            fill(playwright, work)
        dump = subprocess.run(["docker", "exec", verify.DB_NAME, "pg_dump", "-U", "invoices", "--no-owner", "--no-privileges", "invoices"],
                              check=True, capture_output=True).stdout
        (OUTPUT / "demo.sql").write_bytes(dump)
        shutil.copytree(work / "files", OUTPUT / "files")
    finally:
        for process in (app, idle):
            process.terminate()
            process.wait()
        subprocess.run(["docker", "rm", "-f", verify.DB_NAME], capture_output=True)
    print("Saved in", OUTPUT)


if __name__ == "__main__":
    main()
