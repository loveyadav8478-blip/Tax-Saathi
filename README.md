<p align="center"><img src="docs/media/banner.png" alt="Tax Saathi: GST invoices read by a local model, checked by rules, approved by a person"></p>

<p align="center">
  <a href="https://github.com/nikz055/Tax-Saathi/actions/workflows/ci.yml"><img src="https://github.com/nikz055/Tax-Saathi/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <img src="https://img.shields.io/badge/Java-21-6b1730" alt="Java 21">
  <img src="https://img.shields.io/badge/Spring_Boot-4.1-6b1730" alt="Spring Boot 4.1">
  <img src="https://img.shields.io/badge/React-19-6b1730" alt="React 19">
  <img src="https://img.shields.io/badge/PostgreSQL-17-6b1730" alt="PostgreSQL 17">
  <img src="https://img.shields.io/badge/Ollama-local-6b1730" alt="Ollama, local">
</p>

Tax Saathi turns a month of supplier PDFs into a checked GST purchase register. It is built for Indian CA firms and runs on one computer, so client invoices are never uploaded anywhere.

<p align="center"><a href="https://cdn.jsdelivr.net/gh/nikz055/Tax-Saathi@main/docs/media/demo.mp4"><img src="docs/media/demo.gif" alt="Invoices are read, a supplier's mistake is flagged, and a misread quantity is corrected" width="800"></a></p>
<p align="center"><a href="https://cdn.jsdelivr.net/gh/nikz055/Tax-Saathi@main/docs/media/demo.mp4"><b>Watch the full demo</b></a></p>

## The problem

CA firms type supplier invoices into Excel or Tally by hand, close to the GST deadline. A single wrong digit can become a wrong tax claim.

A language model can read an invoice, but it also misreads some, and nothing in its answer shows which. Tax Saathi treats the model's answer as a claim that has to be checked. Java rules compare it with the text of the PDF and with GST arithmetic. Whatever fails goes to a person.

## What it does

- Reads text PDFs with a 3 to 4 billion parameter model in [Ollama](https://ollama.com).
- Checks GSTIN check digits, item and invoice totals, tax rates, CGST and SGST against IGST, dates, the buyer, and duplicates.
- Refuses scans, credit notes and other files it cannot read correctly, and says why.
- Shows the PDF beside the values, with each problem explained.
- Keeps every correction beside the value the model first read.
- Exports the approved invoices to Excel, along with a list of every file that was left out.

<table>
  <tr>
    <td width="50%"><img src="docs/media/month.png" alt="A month of invoices with a progress bar, filters and status for each invoice"></td>
    <td width="50%"><img src="docs/media/review.png" alt="An invoice PDF beside the values, with a wrong amount flagged"></td>
  </tr>
  <tr>
    <td>A month of invoices, with the doubtful ones first</td>
    <td>A supplier's mistake: 18 × 96 is 1,728, and the invoice says 1,536</td>
  </tr>
</table>

## How it works

<p align="center"><img src="docs/media/architecture.png" width="860" alt="Architecture: the text of each PDF goes to a local model, its answer is compared with the PDF, GST rules check it, and a person approves or corrects it before it reaches the Excel register."></p>

1. Uploads go into a job queue in PostgreSQL, so a crash or restart loses nothing.
2. The model fills a fixed JSON schema. Its raw answer is stored, and a database trigger blocks any change to it.
3. Values that are not printed in the PDF are rejected.
4. The rules alone decide whether an invoice is clean. The model has no say in it.
5. A unique index allows only one approved copy of an invoice.

## Quick start

You need Windows, JDK 21, Docker Desktop and [Ollama](https://ollama.com).

To look around with made-up data, which needs no model:

```
git clone https://github.com/nikz055/Tax-Saathi.git
cd Tax-Saathi
.\start.cmd demo
./start.sh demo         # Linux and macOS
```

Open http://localhost:8080 when the window shows `Started InvoiceProcessorApplication`.

To read your own invoices:

```
ollama pull qwen3.5:4b
.\start.cmd
./start.sh              # Linux and macOS
```

[Using Tax Saathi](docs/usage.md) covers reviewing, exporting and settings.

## Accuracy

A first benchmark on 7 real invoices, with labels typed by hand:

| | qwen3.5:4b | phi4-mini | granite4.2:3b |
|---|---|---|---|
| Wrong GST values in invoices marked clean | 0 of 6 | 0 of 5 | 0 of 5 |
| Invoices that needed no typing | 6 of 7 | 5 of 7 | 5 of 7 |
| Key fields right | 63 of 63 | 62 of 63 | 60 of 63 |

Seven invoices are too few to prove anything, and the prompts were tuned on the same seven. The target is wrong values in fewer than 2% of clean invoices, and showing that takes about 150 of them. Until then, compare clean invoices with the PDF too. [Details and how to run it](docs/benchmark.md).

## Tests

`.\mvnw.cmd verify` runs 291 tests against a real PostgreSQL. It then takes one invoice from upload to Excel in containers that have no network, which proves that the app works offline. A stand-in answers for the model there, so this does not measure accuracy.

[CONTRIBUTING.md](CONTRIBUTING.md) lists the rules the code must keep and the test that enforces each one.

## Limits

- Scanned invoices are refused, because there is no OCR yet.
- The app has no login. It accepts connections only from the computer it runs on.
- `start.cmd` is for Windows; use `./start.sh` (or `./start.sh demo`) on Linux and macOS.
- It prepares a purchase register. It does not file returns or reconcile with GSTR-2B.

## Contributing

Start with the issues marked [good first issue](https://github.com/nikz055/Tax-Saathi/labels/good%20first%20issue). The demo and all tests run without a GPU or a model. [CONTRIBUTING.md](CONTRIBUTING.md) has the steps. Please never attach a real invoice.

## Licence

[MIT](LICENSE)

## Credits

The screen uses [Anek Latin](https://github.com/EkType/Anek) under the SIL Open Font License. All companies, GSTINs and invoices in `samples/` are invented.
