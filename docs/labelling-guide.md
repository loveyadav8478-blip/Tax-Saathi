# Labelling guide

A label is the correct answer for one invoice, typed by you. The benchmark compares each model's output with it, so a mistake in a label counts against a model that was right.

## Set up

Keep real invoices outside this project, because they contain personal data:

```
C:\invoice-eval\
    pdfs\      amazon-01.pdf
    labels\    amazon-01.json
```

A PDF and its label share the same name.

## Steps

Run these from the project folder.

1. Put the PDFs in `pdfs`. Use the original download, not a scan or a photo.
2. Fill in the labels. This opens each PDF that has no finished label and asks for its values one by one:

   ```
   .\fill-labels.cmd C:\invoice-eval
   ```

   Press Enter when something isn't printed, and type `stop` to end. Run it again to go on, or add a name such as `amazon-01` to redo one label.
3. To edit a label by hand, open its JSON file in `labels`. `check-labels` with `--create-missing` makes blank ones.
4. Check your work:

   ```
   .\check-labels.cmd C:\invoice-eval
   ```

5. Fix every `ERROR`. For each `WARNING`, look at the PDF again. If the label is right, leave it.

Type the values yourself. If a model fills in the labels, the benchmark measures how well models agree with that model, not how accurate they are.

## One PDF, several invoices

Online orders often put two invoices in one file, such as the product on page 1 and a marketplace fee on page 2. If each page has its own invoice number, split the file. For `pdfs\amazon-01.pdf`:

```
.\check-labels.cmd C:\invoice-eval --split amazon-01
```

This creates `amazon-01-1.pdf` and `amazon-01-2.pdf`, and moves the original to `originals`. Label each part separately. Don't split an invoice that simply runs over several pages.

Some marketplaces add a delivery bill and a consignment note to the seller's invoice. Split those files too. Label the delivery bill as `BILL_OF_SUPPLY`, and delete the consignment note, because it is not an invoice.

## Rules

- **Copy what is printed.** Don't correct the supplier's spelling or arithmetic.
- **Not printed means `null`.** The exceptions are the tax fields, `cess` and `roundOff` on the invoice itself: use `0` when there is none.
- **Amounts** are plain numbers: `123456.50`, not `1,23,456.50` or `"123456.50"`.
- **Dates** are `YYYY-MM-DD`. Indian invoices print the day first, so 05/11/2026 is `2026-11-05`.
- **Codes are text in quotes:** GSTINs, HSN codes and state codes.

## Invoice fields

| Field | What to enter |
|---|---|
| `supported` | `true`, or `false` if the document is in the unsupported list below |
| `supplierGstin` | The seller's GSTIN. On a marketplace order, use the seller's, not the marketplace's |
| `supplierName` | The seller's name as printed |
| `buyerGstin` | The customer's GSTIN. `null` on most personal purchases |
| `invoiceNumber` | Exactly as printed, including slashes and dashes. Not the order number |
| `invoiceDate` | The invoice date, not the order date |
| `placeOfSupply` | The two-digit state code, such as `"32"` for Kerala. If only the state's name is printed, look up its code. It can differ from the place of delivery |
| `taxableValue` | The total before tax and after discounts. If no total is printed, add up the lines |
| `cgst`, `sgst`, `igst`, `cess` | Invoice totals. `0` if not charged. UTGST goes in `sgst` |
| `roundOff` | Negative if it lowers the total |
| `total` | The final amount payable |

## Line fields

Add one entry per printed line, in the same order. Delivery charges and other fees with their own line count as lines.

| Field | What to enter |
|---|---|
| `description` | The item text. Leave out serial numbers and product codes printed on separate lines |
| `hsnSac` | Digits only. Amazon's fee invoices print it below the table as "Service Accounting Code" |
| `quantity`, `rate` | As printed, without the unit. If no quantity is printed, use `null`. The benchmark treats that like 1. If only a gross amount for one piece is printed, that is the rate |
| `taxableValue` | The line's amount before tax and after its discount. Required |
| `gstRate` | The full rate: `18`, even if it is printed as CGST 9% and SGST 9% |
| `cgst`, `sgst`, `igst`, `cess` | The line's tax. `null` if the invoice shows tax only as a total |

## Unsupported documents

Include about five, because the app must refuse them correctly. Fill in only these two fields and delete the rest:

```json
{
  "supported": false,
  "unsupportedReason": "SCANNED"
}
```

The reasons are `SCANNED`, `PASSWORD_PROTECTED`, `CREDIT_OR_DEBIT_NOTE`, `REVERSE_CHARGE`, `BILL_OF_SUPPLY`, `UNREGISTERED_SUPPLIER`, `IMPORT` and `MULTIPLE_INVOICES`.

**Watch the title "Tax Invoice/Bill of Supply/Cash Memo".** Some online sellers print it on every invoice. If GST is charged, it is a tax invoice and is supported.

## What to collect

Variety matters more than quantity. Ten layouts teach you more than fifty invoices from one shop. Aim for:

- at least 15 suppliers, with no more than 5 invoices from any one
- at least 10 invoices with a **buyer GSTIN**. Personal purchases rarely have one, so ask family or friends who run a business. CA firms mostly handle this kind
- both CGST with SGST, and IGST
- at least 5 invoices with more than one page
- at least 5 invoices with two or more GST rates

`samples/synthetic` has nine finished examples.

## How many invoices

- **About 10** show the first mistakes, so start the benchmark then.
- **About 30** are enough to choose a model with some confidence.
- **About 50** measure accuracy field by field.
- **About 150 clean invoices without one silent error** are needed to show, with 95% confidence, that the silent error rate is below 2%. With 50, the true rate can still be 5.8%.
