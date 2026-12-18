# Contributing

Fixes, new invoice layouts and reports from people who file GST returns are all welcome.

**Never put a real invoice in an issue, a pull request or a test.** Use invented values, such as the GSTIN `32AAAAA0000A1ZB`.

## Your first change

1. Pick an issue marked [good first issue](https://github.com/nikz055/Tax-Saathi/labels/good%20first%20issue) and comment that you are taking it. For anything larger, open an issue first, so we agree on it before you spend the time.
2. Fork the repository, then clone your fork and make a branch:

   ```
   git clone https://github.com/YOUR-NAME/Tax-Saathi.git
   cd Tax-Saathi
   git switch -c short-name-of-the-change
   ```

3. Look around with `.\start.cmd demo` on Windows. It uses made-up data and needs no model and no GPU.
4. Make the change, with a test that fails without it.
5. Run the [checks](#checks).
6. Push the branch and open a pull request. The same checks run there, and they must pass before it is merged.

Contributions are published under the [MIT licence](LICENSE) of the project.

## Layout

| Folder | What it holds |
|---|---|
| `src/main/java/com/localinvoice/intake` | Upload, job queue, stored files |
| `.../extraction` | PDF text, the model, corrections to what it read |
| `.../validation` | GST rules |
| `.../review` | Corrections and approval |
| `.../export` | The Excel register |
| `.../evaluation` | Labels and the model benchmark |
| `frontend` | The React screen. Its build in `src/main/resources/static` is committed, so running the app needs no Node |
| `samples` | Made-up invoices, the demo data and the scripts that generate them |
| `scripts` | Drives the built app in a real browser |

## Checks

Docker must be running. The tests start their own PostgreSQL and need no Ollama.

```
.\mvnw.cmd test       # unit and integration tests
.\mvnw.cmd verify     # the same, plus one invoice from upload to Excel in containers without a network
```

On Linux and macOS, use `./mvnw` instead.

For the screen, with Node 22 or newer:

```
cd frontend
npm ci
npm test
npm run build         # commit the result, CI compares it with the source
```

To drive the finished app in a browser and keep screenshots:

```
pip install playwright
playwright install chromium
.\mvnw.cmd -DskipTests package
python scripts/verify.py evidence
```

## Rules, and what enforces them

| Rule | Enforced by |
|---|---|
| No wrong value is marked clean | `SilentErrorTest`. Add each new kind of wrong answer there first |
| The status comes from rules, never from the model | `GstRules` |
| What the model said is never changed | A trigger on `extraction_run`, `SchemaTest` |
| Only one approved copy of an invoice | The index `uq_invoice_approved`, `SchemaTest` |
| The benchmark runs the same code as the app | Both call `Extractor` |
| The model sees the same text on Windows and Linux | `ColumnAwareStripperTest` |
| Nothing needs the internet | `OfflineIT` |
| No data from real invoices in the repository | `RepositoryTest` |
| The committed screen matches its source | CI |

Labels for the benchmark are typed by a person. If a model fills them in, the benchmark measures agreement instead of accuracy.
