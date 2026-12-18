# Using Tax Saathi

## Review an invoice

Open an invoice to see the PDF beside the values. Problems are orange and keep the invoice from being approved. Notes are yellow and do not.

- Correct a value, then choose **Save and check** (Ctrl+S). Every rule runs again on the new values.
- When the app doubts a value that is right, choose **Matches the PDF**. This settles a doubt about the reading, never a failed rule.
- Choose **Approve** (Ctrl+Enter) when no problem is left. The next waiting invoice opens.
- **Reopen** takes an approval back.
- For a second copy, or an invoice that is not the client's, choose **Leave out** in the row's menu. Nothing is deleted, and **Put back** undoes it.

Every correction is stored beside the value the app first read.

## Export the month

**Export to Excel** saves a workbook with three sheets:

| Sheet | Contents |
|---|---|
| Purchase register | One row for each approved invoice, with totals that follow the filter |
| Items | Every item on those invoices, with its HSN code and GST rate |
| Not included | The files that are not in the register, and why |

Exported invoices can no longer be changed. Each export holds the whole month, so a lost file can be made again. The column "In an earlier export" shows which invoices are new.

## Demo data

`.\start.cmd demo` opens 6 invented clients and 46 invented invoices in a database of their own. Your data is not touched, and `.\start.cmd` opens it again. The demo starts afresh each time, so whatever you change or upload there is lost.

Some invoices are wrong on purpose: a misread quantity, a value that does not add up, the wrong buyer, the wrong kind of tax, a second copy, a scan and a credit note. The readings in the demo come from a script. To see the real model work, upload the files in `samples/demo/to-upload`.

## Settings

| Variable | Default | Meaning |
|---|---|---|
| `MODEL` | `qwen3.5:4b` | Any model that `ollama list` shows |
| `OLLAMA_URL` | `http://localhost:11434` | Where Ollama listens |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | The PostgreSQL in `compose.yaml` | Your own PostgreSQL instead |
| `STORAGE_DIR` | `data/files` | Where uploaded files are kept |

For example, in PowerShell:

```
$env:MODEL = "phi4-mini"
.\start.cmd
```

After changing the model, choose **Read again** in an invoice's menu. The app refuses this for an invoice you have corrected, because a new reading would discard your work.

Other settings are under `app.extraction` in `src/main/resources/application.yml`. The prompts are in `src/main/resources/prompts`.

## If something does not work

- http://localhost:8080/api/status shows whether Ollama answers and which models are missing.
- `start.cmd` says so when another program uses port 8080.
- `docker compose down` stops the database and keeps its data.
