# Benchmark

The benchmark lets each candidate model read the same labelled invoices through the same code as the app, then compares the results with labels typed by a person.

## Result so far

18 December 2026, prompt v2, 7 real invoices:

| | qwen3.5:4b | phi4-mini | granite4.2:3b |
|---|---|---|---|
| Wrong GST values in invoices marked clean | 0 of 6 | 0 of 5 | 0 of 5 |
| Invoices that needed no typing | 6 of 7 | 5 of 7 | 5 of 7 |
| Key fields right | 63 of 63 | 62 of 63 | 60 of 63 |
| All invoice fields right | 91 of 91 | 90 of 91 | 88 of 91 |
| Item fields right | 82 of 90 | 83 of 90 | 87 of 90 |

**How far to trust this:** not far yet. The prompts and corrections were tuned on these same 7 invoices, so the scores are optimistic. None of the 7 shows a buyer GSTIN. With 0 errors in 6 clean invoices, the true error rate could still be as high as 39% (95% confidence). Showing that it is below 2% takes about 150 clean invoices without an error.

The invoices themselves are private and not in this repository.

## Run it

Label your invoices first, as described in the [labelling guide](labelling-guide.md), and check the labels:

```
.\check-labels.cmd C:\path\to\invoice-eval
```

Then start Ollama, close the app, and run:

```
.\benchmark.cmd C:\path\to\invoice-eval
```

Add `--models phi4-mini,granite4.2:3b` or `--prompts v1,v2` to choose what is compared. The database is not needed.

The models' answers are saved in `invoice-eval\benchmark`, so you can stop and start again, and a change in the Java code is measured in seconds. Two files come out:

- `report.md` holds only counts and can be published.
- `mistakes-PRIVATE.md` lists every wrong value. It quotes your invoices, so keep it private.

## Real invoices stay out of the repository

Keep them in a folder outside this one. `.gitignore` blocks `eval-data/`, `data/` and every PDF outside `samples/`, and `RepositoryTest` fails when it finds a GSTIN, order number or phone number that is not invented.
