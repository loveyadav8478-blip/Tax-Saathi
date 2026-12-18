# Security

## Report a problem

Please do not open a public issue. [Send a private report](https://github.com/nikz055/Tax-Saathi/security/advisories/new) instead, with the steps to see the problem. Leave out data from real invoices.

This is a small project without a fixed response time. Only the latest version on `main` gets fixes.

## What the app protects, and what it does not

- It accepts connections only from the computer it runs on, and has no login. Anyone who can use that computer account can open it.
- Invoices and the database are not encrypted by the app. Use disk encryption, such as BitLocker.
- The text of an invoice goes to the Ollama address in the settings. By default that is the same computer. If you change `OLLAMA_URL`, the text goes to the address you enter.

A way to reach the app from another computer, to run code through an uploaded PDF, or to change a stored model answer is a security problem. A misread value is a bug, so report that as an issue.
