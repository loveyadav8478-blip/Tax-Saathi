"""Creates the synthetic invoices and their labels in samples/synthetic.

Every business, GSTIN and amount here is invented. Needs: pip install reportlab pymupdf
"""

import json
from decimal import Decimal, ROUND_HALF_UP
from pathlib import Path

import pymupdf
from reportlab.lib import colors
from reportlab.lib.pagesizes import A4
from reportlab.pdfgen import canvas
from reportlab.lib.styles import getSampleStyleSheet
from reportlab.platypus import Paragraph, SimpleDocTemplate, Spacer, Table, TableStyle

OUTPUT_FOLDER = Path(__file__).parent / "synthetic"
PDF_FOLDER = OUTPUT_FOLDER / "pdfs"
LABEL_FOLDER = OUTPUT_FOLDER / "labels"

GSTIN_ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"
ZERO = Decimal("0.00")


def make_gstin(first_14):
    """Adds the checksum character, so the invented GSTIN passes validation."""
    total = 0
    for position, character in enumerate(first_14):
        if position % 2 == 0:
            weight = 1
        else:
            weight = 2
        product = GSTIN_ALPHABET.index(character) * weight
        total += product // 36
        total += product % 36
    check_value = (36 - total % 36) % 36
    return first_14 + GSTIN_ALPHABET[check_value]


def round_money(value):
    return value.quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)


def format_indian(value):
    """Formats 123456.5 as 1,23,456.50."""
    sign = ""
    if value < 0:
        sign = "-"
    whole, fraction = str(round_money(abs(value))).split(".")
    if len(whole) > 3:
        groups = [whole[-3:]]
        rest = whole[:-3]
        while len(rest) > 2:
            groups.insert(0, rest[-2:])
            rest = rest[:-2]
        if rest:
            groups.insert(0, rest)
        whole = ",".join(groups)
    return sign + whole + "." + fraction


def build_lines(items, inter_state):
    """Works out the taxable value and tax of each line."""
    lines = []
    for description, hsn, quantity, rate, gst_rate in items:
        taxable = round_money(Decimal(quantity) * Decimal(rate))
        line = {
            "description": description,
            "hsnSac": hsn,
            "quantity": Decimal(quantity),
            "rate": Decimal(rate),
            "taxableValue": taxable,
            "gstRate": Decimal(gst_rate),
            "cgst": ZERO,
            "sgst": ZERO,
            "igst": ZERO,
            "cess": None,
        }
        if inter_state:
            line["igst"] = round_money(taxable * Decimal(gst_rate) / 100)
        else:
            half_tax = round_money(taxable * Decimal(gst_rate) / 200)
            line["cgst"] = half_tax
            line["sgst"] = half_tax
        lines.append(line)
    return lines


def add_up(lines, field):
    total = ZERO
    for line in lines:
        total += line[field]
    return total


def build_label(invoice):
    lines = build_lines(invoice["items"], invoice["inter_state"])
    taxable = add_up(lines, "taxableValue")
    cgst = add_up(lines, "cgst")
    sgst = add_up(lines, "sgst")
    igst = add_up(lines, "igst")
    exact_total = taxable + cgst + sgst + igst
    if invoice["round_total"]:
        total = round_money(exact_total.quantize(Decimal("1"), rounding=ROUND_HALF_UP))
    else:
        total = exact_total
    return {
        "supported": True,
        "unsupportedReason": None,
        "supplierGstin": invoice["supplier_gstin"],
        "supplierName": invoice["supplier_name"],
        "buyerGstin": invoice["buyer_gstin"],
        "invoiceNumber": invoice["number"],
        "invoiceDate": invoice["date"],
        "placeOfSupply": invoice["place_code"],
        "taxableValue": taxable,
        "cgst": cgst,
        "sgst": sgst,
        "igst": igst,
        "cess": ZERO,
        "roundOff": total - exact_total,
        "total": total,
        "lines": lines,
    }


def draw_invoice(invoice, label, pdf_path):
    styles = getSampleStyleSheet()
    body = styles["BodyText"]
    small = styles["BodyText"].clone("Small", fontSize=8, leading=10)
    story = []
    story.append(Paragraph("SYNTHETIC SAMPLE - NOT A REAL INVOICE", small))
    story.append(Paragraph(invoice["title"], styles["Title"]))

    buyer_text = "<b>Bill to:</b> " + invoice["buyer_name"]
    if invoice["buyer_gstin"] is not None:
        buyer_text += "<br/>GSTIN: " + invoice["buyer_gstin"]
    supplier_text = "<b>" + invoice["supplier_name"] + "</b><br/>" + invoice["supplier_address"]
    supplier_text += "<br/>GSTIN: " + invoice["supplier_gstin"]
    details_text = invoice["number_caption"] + ": " + invoice["number"]
    details_text += "<br/>Date: " + invoice["printed_date"]
    details_text += "<br/>Place of supply: " + invoice["place_name"] + " (" + invoice["place_code"] + ")"
    details_text += "<br/>Whether tax is payable under reverse charge: " + invoice.get("reverse_charge", "No")
    header = Table(
        [[Paragraph(supplier_text, body), Paragraph(details_text, body)], [Paragraph(buyer_text, body), ""]],
        colWidths=[270, 250],
    )
    header.setStyle(TableStyle([("VALIGN", (0, 0), (-1, -1), "TOP")]))
    story.append(header)
    story.append(Spacer(1, 10))

    if invoice["inter_state"]:
        tax_headings = ["IGST"]
    else:
        tax_headings = ["CGST", "SGST"]
    rows = [["#", "Description", "HSN/SAC", "Qty", "Rate", "Taxable value", "GST %"] + tax_headings]
    for index, line in enumerate(label["lines"], start=1):
        row = [
            str(index),
            Paragraph(line["description"], small),
            line["hsnSac"],
            str(line["quantity"]),
            format_indian(line["rate"]),
            format_indian(line["taxableValue"]),
            str(line["gstRate"]),
        ]
        if invoice["inter_state"]:
            row.append(format_indian(line["igst"]))
        else:
            row.append(format_indian(line["cgst"]))
            row.append(format_indian(line["sgst"]))
        rows.append(row)
    if invoice["inter_state"]:
        widths = [22, 168, 52, 32, 62, 74, 36, 70]
    else:
        widths = [22, 132, 52, 32, 60, 70, 36, 56, 56]
    items_table = Table(rows, colWidths=widths, repeatRows=1)
    items_table.setStyle(
        TableStyle(
            [
                ("FONTSIZE", (0, 0), (-1, -1), 8),
                ("GRID", (0, 0), (-1, -1), 0.4, colors.grey),
                ("BACKGROUND", (0, 0), (-1, 0), colors.whitesmoke),
                ("ALIGN", (3, 0), (-1, -1), "RIGHT"),
                ("VALIGN", (0, 0), (-1, -1), "MIDDLE"),
            ]
        )
    )
    story.append(items_table)
    story.append(Spacer(1, 10))

    totals = [["Taxable value", format_indian(label["taxableValue"])]]
    if invoice["inter_state"]:
        totals.append(["IGST", format_indian(label["igst"])])
    else:
        totals.append(["CGST", format_indian(label["cgst"])])
        totals.append(["SGST", format_indian(label["sgst"])])
    if label["roundOff"] != 0:
        totals.append(["Round off", format_indian(label["roundOff"])])
    totals.append([invoice["total_caption"], "Rs. " + format_indian(label["total"])])
    totals_table = Table(totals, colWidths=[110, 100], hAlign="RIGHT")
    totals_table.setStyle(
        TableStyle(
            [
                ("ALIGN", (1, 0), (1, -1), "RIGHT"),
                ("FONTNAME", (0, -1), (-1, -1), "Helvetica-Bold"),
                ("LINEABOVE", (0, -1), (-1, -1), 0.8, colors.black),
            ]
        )
    )
    story.append(totals_table)
    if "small_print" in invoice:
        story.append(Spacer(1, 20))
        story.append(Paragraph(invoice["small_print"], small))

    document = SimpleDocTemplate(
        str(pdf_path), pagesize=A4, leftMargin=36, rightMargin=36, topMargin=36, bottomMargin=36,
        title="Synthetic sample invoice", invariant=1,
    )
    document.build(story)


def to_json_value(value):
    """json cannot write Decimal, and whole numbers look better without .0."""
    if isinstance(value, Decimal):
        if value == value.to_integral_value():
            return int(value)
        return float(value)
    raise TypeError("Cannot write " + str(type(value)))


def write_label(label, name):
    text = json.dumps(label, indent=2, default=to_json_value)
    (LABEL_FOLDER / (name + ".json")).write_text(text + "\n", encoding="utf-8", newline="\n")


def write_unsupported_label(reason, name):
    write_label({"supported": False, "unsupportedReason": reason}, name)


def make_scan(source_path, scan_path):
    """Turns each page into a picture, so the PDF has no text layer."""
    source = pymupdf.open(source_path)
    scan = pymupdf.open()
    for page in source:
        picture = page.get_pixmap(dpi=110, colorspace=pymupdf.csGRAY)
        new_page = scan.new_page(width=page.rect.width, height=page.rect.height)
        new_page.insert_image(new_page.rect, stream=picture.tobytes("jpeg"))
    scan.save(scan_path, no_new_id=True)


def draw_online_order_page(invoice, label, pdf_path):
    """Copies the habits of marketplace invoices: seller and customer side by side, and CGST above SGST."""
    page = canvas.Canvas(str(pdf_path), pagesize=A4, invariant=1)
    page.setFont("Helvetica", 7)
    page.drawString(36, 815, "SYNTHETIC SAMPLE - NOT A REAL INVOICE")
    page.setFont("Helvetica-Bold", 11)
    page.drawRightString(560, 800, invoice["title"])
    page.setFont("Helvetica", 9)

    left_lines = ["Sold By :", invoice["supplier_name"]]
    left_lines += invoice["supplier_address"].split(", ")
    left_lines += ["", "GST Registration No: " + invoice["supplier_gstin"]]
    right_lines = ["Billing Address :"] + invoice["buyer_name"].split(", ")
    right_lines += ["State/UT Code: " + invoice["place_code"], "", "Shipping Address :"]
    right_lines += invoice["buyer_name"].split(", ")
    right_lines += ["Place of supply: " + invoice["place_name"].upper()]
    right_lines += [invoice["number_caption"] + " : " + invoice["number"]]
    right_lines += ["Invoice Date : " + invoice["printed_date"]]
    left_lines += ["", "", "Order Number: 900-1122334-5566778", "Order Date: 01.12.2026"]
    top = 770
    for index, text in enumerate(left_lines):
        page.drawString(36, top - 13 * index, text)
    for index, text in enumerate(right_lines):
        page.drawString(340, top - 13 * index, text)

    columns = {
        "number": 36, "description": 56, "price": 285, "discount": 325, "quantity": 345,
        "net": 400, "tax_rate": 430, "tax_type": 460, "tax": 505, "total": 560,
    }
    y = 560
    headings = [
        ("Sl. No", 36), ("Description", 70), ("Unit Price", 250), ("Qty", 330), ("Net Amount", 350),
        ("Tax Rate", 405), ("Tax Type", 440), ("Tax Amount", 475), ("Total Amount", 525),
    ]
    page.setFont("Helvetica-Bold", 6.5)
    for heading, x in headings:
        page.drawString(x, y, heading)
    page.setFont("Helvetica", 8)
    y -= 18
    for index, line in enumerate(label["lines"], start=1):
        page.drawString(columns["number"], y, str(index))
        page.drawString(columns["description"], y, line["description"])
        page.drawString(columns["description"], y - 11, "HSN:" + line["hsnSac"])
        page.drawRightString(columns["price"], y, "Rs." + format_indian(line["rate"]))
        page.drawRightString(columns["quantity"], y, str(line["quantity"]))
        page.drawRightString(columns["net"], y, "Rs." + format_indian(line["taxableValue"]))
        page.drawRightString(columns["tax_rate"], y, str(line["gstRate"]) + "%")
        page.drawRightString(columns["tax_type"], y, "IGST")
        page.drawRightString(columns["tax"], y, "Rs." + format_indian(line["igst"]))
        page.drawRightString(columns["total"], y, "Rs." + format_indian(line["taxableValue"] + line["igst"]))
        y -= 30
    page.drawString(36, y, invoice["total_caption"] + ":")
    page.drawRightString(columns["tax"], y, "Rs." + format_indian(label["igst"]))
    page.drawRightString(columns["total"], y, "Rs." + format_indian(label["total"]))
    page.drawString(36, y - 30, "Whether tax is payable under reverse charge - No")
    page.drawString(36, y - 45, "Page 1 of 1")
    page.save()


def draw_bill_of_supply(pdf_path):
    """A seller under the composition scheme charges no GST and shows no tax columns."""
    styles = getSampleStyleSheet()
    body = styles["BodyText"]
    story = []
    story.append(Paragraph("SYNTHETIC SAMPLE - NOT A REAL INVOICE", body))
    story.append(Paragraph("BILL OF SUPPLY", styles["Title"]))
    story.append(Paragraph("<b>Pretend Village Bakery</b><br/>3 Mock Street, Thrissur, Kerala", body))
    story.append(Paragraph("GSTIN: " + make_gstin("32FFFFF0000F1Z"), body))
    story.append(Paragraph("Composition taxable person, not eligible to collect tax on supplies", body))
    story.append(Paragraph("Bill No: PVB-391<br/>Date: 09/11/2026", body))
    story.append(Spacer(1, 10))
    rows = [
        ["Item", "Qty", "Rate", "Amount"],
        ["Whole wheat bread", "20", "45.00", "900.00"],
        ["Tea cake", "6", "120.00", "720.00"],
        ["Total", "", "", "1,620.00"],
    ]
    story.append(Table(rows, colWidths=[200, 50, 80, 80], hAlign="LEFT"))
    document = SimpleDocTemplate(str(pdf_path), pagesize=A4, title="Synthetic sample bill", invariant=1)
    document.build(story)


def make_online_order(product_invoice, order_path):
    """One file with the seller's invoice on page 1 and the marketplace's fee invoice on page 2."""
    fee_invoice = dict(product_invoice)
    fee_invoice["supplier_name"] = "Imaginary Marketplace Services"
    fee_invoice["supplier_address"] = "5 Invented Avenue, Bengaluru, Karnataka"
    fee_invoice["supplier_gstin"] = make_gstin("29GGGGG0000G1Z")
    fee_invoice["number"] = "IMS-552071"
    fee_invoice["items"] = [("Marketplace fee", "998319", "1", "4.24", "18")]

    parts = []
    for index, invoice in enumerate([product_invoice, fee_invoice], start=1):
        part_path = order_path.with_name("part-" + str(index) + ".pdf")
        draw_online_order_page(invoice, build_label(invoice), part_path)
        parts.append(part_path)
    order = pymupdf.open()
    for part_path in parts:
        part = pymupdf.open(part_path)
        order.insert_pdf(part)
        part.close()
        part_path.unlink()
    order.save(order_path, no_new_id=True)


def long_item_list():
    products = [
        ("A4 copier paper, 500 sheets", "4802", "245.00", "12"),
        ("Gel pen, blue, box of 10", "9608", "96.50", "18"),
        ("Spiral notebook, 200 pages", "4820", "72.00", "12"),
        ("Box file, laminated", "4819", "118.00", "18"),
        ("Stapler, medium", "8472", "164.75", "18"),
    ]
    items = []
    for number in range(45):
        description, hsn, rate, gst_rate = products[number % len(products)]
        quantity = str(2 + number % 7)
        items.append((description + " (lot " + str(number + 1) + ")", hsn, quantity, rate, gst_rate))
    return items


def sample_invoices():
    buyer_gstin = make_gstin("32AAAAA0000A1Z")
    return {
        "01-same-state": {
            "title": "TAX INVOICE",
            "supplier_name": "Sample Backwater Electricals",
            "supplier_address": "1 Example Road, Kochi, Kerala",
            "supplier_gstin": make_gstin("32BBBBB0000B1Z"),
            "buyer_name": "Demo Traders, Thrissur, Kerala",
            "buyer_gstin": buyer_gstin,
            "number_caption": "Invoice No",
            "number": "SBE/26-27/0142",
            "date": "2026-11-05",
            "printed_date": "05/11/2026",
            "place_name": "Kerala",
            "place_code": "32",
            "inter_state": False,
            "round_total": False,
            "total_caption": "Grand total",
            "items": [
                ("LED tube light, 20 W", "9405", "12", "285.00", "18"),
                ("Copper wire, 1.5 sq mm, 90 m coil", "8544", "3", "1640.50", "18"),
            ],
        },
        "02-other-state-mixed-rates": {
            "title": "Tax Invoice",
            "supplier_name": "Example Deccan Supplies",
            "supplier_address": "22 Placeholder Street, Bengaluru, Karnataka",
            "supplier_gstin": make_gstin("29CCCCC0000C1Z"),
            "buyer_name": "Demo Traders, Thrissur, Kerala",
            "buyer_gstin": buyer_gstin,
            "number_caption": "Invoice #",
            "number": "EDS-2026-00871",
            "date": "2026-11-18",
            "printed_date": "18-Nov-2026",
            "place_name": "Kerala",
            "place_code": "32",
            "inter_state": True,
            "round_total": True,
            "total_caption": "Invoice total",
            "small_print": "Terms: goods may be returned within 7 days. A credit note is issued for approved returns. "
            "Reverse charge does not apply to this supply.",
            "items": [
                ("Office chair, mesh back", "9401", "8", "14350.00", "18"),
                ("Desk calendar 2027", "4910", "25", "84.30", "12"),
                ("Printed reference book", "4901", "6", "415.00", "0"),
            ],
        },
        "03-many-lines": {
            "title": "TAX INVOICE",
            "supplier_name": "Placeholder Stationery Mart",
            "supplier_address": "7 Sample Lane, Coimbatore, Tamil Nadu",
            "supplier_gstin": make_gstin("33DDDDD0000D1Z"),
            "buyer_name": "Demo Traders, Thrissur, Kerala",
            "buyer_gstin": buyer_gstin,
            "number_caption": "Bill No",
            "number": "PSM 4410",
            "date": "2026-11-27",
            "printed_date": "27.11.2026",
            "place_name": "Kerala",
            "place_code": "32",
            "inter_state": True,
            "round_total": True,
            "total_caption": "Net payable",
            "items": long_item_list(),
        },
        "04-online-order-no-buyer-gstin": {
            "title": "Tax Invoice/Bill of Supply/Cash Memo",
            "supplier_name": "Fictional Online Retail",
            "supplier_address": "Unit 9, Demo Warehouse, Hosur, Tamil Nadu",
            "supplier_gstin": make_gstin("33EEEEE0000E1Z"),
            "buyer_name": "A. Customer, Kochi, Kerala",
            "buyer_gstin": None,
            "number_caption": "Invoice Number",
            "number": "FOR-MAA4-118203",
            "date": "2026-12-02",
            "printed_date": "02.12.2026",
            "place_name": "Kerala",
            "place_code": "32",
            "inter_state": True,
            "round_total": False,
            "total_caption": "TOTAL",
            "items": [
                ("USB-C charging cable, 1 m", "8544", "1", "253.39", "18"),
                ("Shipping charges", "996812", "1", "33.90", "18"),
            ],
        },
    }


def main():
    PDF_FOLDER.mkdir(parents=True, exist_ok=True)
    LABEL_FOLDER.mkdir(parents=True, exist_ok=True)

    invoices = sample_invoices()
    for name, invoice in invoices.items():
        label = build_label(invoice)
        if name.startswith("04"):
            draw_online_order_page(invoice, label, PDF_FOLDER / (name + ".pdf"))
        else:
            draw_invoice(invoice, label, PDF_FOLDER / (name + ".pdf"))
        write_label(label, name)

    credit_note = dict(invoices["01-same-state"])
    credit_note["title"] = "CREDIT NOTE"
    credit_note["number_caption"] = "Credit note No"
    credit_note["number"] = "SBE/CN/0009"
    draw_invoice(credit_note, build_label(credit_note), PDF_FOLDER / "05-credit-note.pdf")
    write_unsupported_label("CREDIT_OR_DEBIT_NOTE", "05-credit-note")

    reverse_charge = dict(invoices["01-same-state"])
    reverse_charge["number"] = "SBE/26-27/0150"
    reverse_charge["reverse_charge"] = "Yes"
    draw_invoice(reverse_charge, build_label(reverse_charge), PDF_FOLDER / "07-reverse-charge.pdf")
    write_unsupported_label("REVERSE_CHARGE", "07-reverse-charge")

    draw_bill_of_supply(PDF_FOLDER / "08-bill-of-supply.pdf")
    write_unsupported_label("BILL_OF_SUPPLY", "08-bill-of-supply")

    make_online_order(invoices["04-online-order-no-buyer-gstin"], PDF_FOLDER / "09-two-invoices.pdf")
    write_unsupported_label("MULTIPLE_INVOICES", "09-two-invoices")

    make_scan(PDF_FOLDER / "01-same-state.pdf", PDF_FOLDER / "06-scan.pdf")
    write_unsupported_label("SCANNED", "06-scan")


if __name__ == "__main__":
    main()
