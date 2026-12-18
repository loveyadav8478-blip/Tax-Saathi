import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { api, ApiError, type Client, type DocumentItem, type InvoiceView, type Issue, type Period } from "./api";
import { goTo } from "./App";
import { Field } from "./Field";
import { Icon } from "./icons";
import { STATUS_NAMES, toneOf } from "./status";
import { monthName } from "./Setup";
import {
  correctionsByField, describe, DETAILS, hasTypingProblem, inputFor, ITEM_FIELDS, itemPath, labelOf, nextToReview,
  PARTS, rupees, sumOfParts, toEdit, toForm, toPaise, TOTAL, type FieldSpec, type FormState,
} from "./values";

interface Props {
  client: Client;
  period: Period;
  item: DocumentItem;
  documents: DocumentItem[];
  refresh: () => Promise<void>;
  setUnsaved: (unsaved: boolean) => void;
  show: (text: string, isError?: boolean) => void;
}

const ONE_RUPEE = 100;

export function Review({ client, period, item, documents, refresh, setUnsaved, show }: Props) {
  const [view, setView] = useState<InvoiceView | null>(null);
  const [form, setForm] = useState<FormState | null>(null);
  const [busy, setBusy] = useState(false);
  const [isStale, setIsStale] = useState(false);
  const newItems = useRef(0);
  const invoiceId = item.invoiceId;
  const next = nextToReview(documents, item.id);
  const listAddress = `#/${client.id}/${period.id}`;

  const accept = useCallback((loaded: InvoiceView) => {
    setView(loaded);
    setForm(toForm(loaded));
    setIsStale(false);
  }, []);

  const load = useCallback(async () => {
    if (invoiceId !== null) {
      try {
        accept(await api.invoice(client.id, invoiceId));
      } catch (error) {
        show((error as Error).message, true);
      }
    }
  }, [accept, client.id, invoiceId, show]);

  useEffect(() => {
    load();
  }, [load]);

  const isDirty = useMemo(
    () => view !== null && form !== null && JSON.stringify(toForm(view)) !== JSON.stringify(form),
    [view, form],
  );
  useEffect(() => setUnsaved(isDirty), [isDirty, setUnsaved]);
  useEffect(() => () => setUnsaved(false), [setUnsaved]);

  /** Runs one request at a time, so a double click cannot save twice. */
  async function act(task: () => Promise<void>) {
    if (busy) {
      return;
    }
    setBusy(true);
    show("");
    try {
      await task();
    } catch (error) {
      show((error as Error).message, true);
      setIsStale(error instanceof ApiError && error.status === 409 && error.message.includes("another tab"));
    } finally {
      setBusy(false);
      refresh().catch(() => undefined);
    }
  }

  async function saveForm(checkedIssues: number[] = []): Promise<InvoiceView> {
    if (hasTypingProblem(form!)) {
      throw new Error("Nothing was saved. Correct the fields marked in red first.");
    }
    const saved = await api.correct(client.id, invoiceId!, toEdit(form!, view!.invoice.version, checkedIssues));
    accept(saved);
    return saved;
  }

  const save = (checkedIssues?: number[]) => act(async () => {
    const saved = await saveForm(checkedIssues);
    const left = saved.issues.filter((issue) => issue.severity === "ERROR").length;
    show(left === 0 ? "Saved. Every check passes." : `Saved. ${left === 1 ? "1 problem is" : `${left} problems are`} left.`);
  });

  const approve = () => act(async () => {
    const current = isDirty ? await saveForm() : view!;
    const left = current.issues.filter((issue) => issue.severity === "ERROR").length;
    if (isDirty && left > 0) {
      show(`Saved but not approved. ${left === 1 ? "1 problem is" : `${left} problems are`} left.`, true);
      return;
    }
    accept(await api.approve(client.id, invoiceId!, current.invoice.version));
    setUnsaved(false);
    await refresh();
    show(`Approved ${item.filename}.${next ? "" : " Nothing else is waiting for you in this month."}`);
    if (next) {
      goTo(client.id, period.id, next.id);
    } else {
      location.hash = listAddress;
    }
  });

  const reopen = () => act(async () => {
    accept(await api.reopen(client.id, invoiceId!, view!.invoice.version));
    show("Reopened. You can change it again.");
  });

  const putBack = () => act(async () => {
    await api.putBack(client.id, item.id);
    await load();
    show("Put back and checked again.");
  });

  const status = view?.invoice.status;
  const canEdit = (status === "CLEAN" || status === "NEEDS_REVIEW") && period.status === "OPEN"
    && (item.status === "CLEAN" || item.status === "NEEDS_REVIEW") && !busy && !isStale;
  const errors = view?.issues.filter((issue) => issue.severity === "ERROR").length ?? 0;

  const shortcuts = useRef({ save: () => {}, approve: () => {} });
  shortcuts.current = {
    save: () => canEdit && save(),
    approve: () => canEdit && (isDirty || errors === 0) && approve(),
  };
  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (!event.ctrlKey && !event.metaKey) {
        return;
      }
      if (event.key === "s") {
        event.preventDefault();
        shortcuts.current.save();
      } else if (event.key === "Enter") {
        event.preventDefault();
        shortcuts.current.approve();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, []);

  return (
    <div className="app-review">
      <header className="review-bar">
        <a className="back" href={listAddress}><Icon name="back" /> All invoices</a>
        <div className="review-title">
          <h1>{item.supplierName ?? item.filename}</h1>
          <p title={item.filename}>
            {item.supplierName && <>{item.filename}, </>}{client.name}, {monthName(period.period)}
          </p>
        </div>
        <span className={`status status-${item.status} ${toneOf(item.status)}`}>{STATUS_NAMES[item.status]}</span>
        {next && <a className="next" href={`${listAddress}/${next.id}`}>Next invoice <Icon name="forward" /></a>}
      </header>
      <div className="review">
        <iframe
          className="pdf"
          title={`PDF of ${item.filename}`}
          src={api.fileUrl(client.id, item.id) + "#view=FitH&navpanes=0"}
        />
        <div className="panel">
          {invoiceId === null ? (
            <p className="empty">{item.unsupportedReason ?? item.lastError ?? "The app has not read this file yet."}</p>
          ) : !view || !form ? (
            <p className="empty">Loading…</p>
          ) : (
            <>
              <Problems view={view} form={form} canEdit={canEdit} onConfirm={(issue) => save([issue.id])} />
              <InvoiceForm
                view={view}
                form={form}
                disabled={!canEdit}
                onChange={setForm}
                newKey={() => `new-${++newItems.current}`}
              />
              <PdfText clientId={client.id} documentId={item.id} />
              <p className="origin">
                Read by {view.run.modelName} in {Math.round(view.run.durationMs / 1000)} s. Your changes are kept beside
                what it read.
              </p>
            </>
          )}
        </div>
      </div>
      {view && (
        <footer className="review-actions">
          {isStale ? (
            <button onClick={load}>Load the new values</button>
          ) : status === "APPROVED" ? (
            <>
              <span>This invoice is approved.</span>
              <button className="secondary" disabled={busy || period.status === "LOCKED"} onClick={reopen}>
                Reopen
              </button>
            </>
          ) : item.status === "LEFT_OUT" ? (
            <>
              <span>This file is left out of the books.</span>
              <button className="secondary" disabled={busy} onClick={putBack}>Put back</button>
            </>
          ) : status === "EXPORTED" ? (
            <span>This invoice is exported and can no longer change.</span>
          ) : (
            <>
              <span className="why">
                {isDirty
                  ? "You have unsaved changes."
                  : errors > 0
                    ? `${errors === 1 ? "1 problem keeps" : `${errors} problems keep`} this from being approved.`
                    : "Every check passes. Compare it with the PDF once more."}
              </span>
              <button className="secondary" disabled={!canEdit} title="Ctrl+S" onClick={() => save()}>
                {isDirty ? "Save and check" : "Check again"}
              </button>
              <button disabled={!canEdit || (!isDirty && errors > 0)} title="Ctrl+Enter" onClick={approve}>
                Approve
              </button>
            </>
          )}
        </footer>
      )}
    </div>
  );
}

function focusField(path: string) {
  const input = document.getElementById(path);
  input?.scrollIntoView({ block: "center" });
  input?.focus();
}

function Problems({ view, form, canEdit, onConfirm }: {
  view: InvoiceView;
  form: FormState;
  canEdit: boolean;
  onConfirm: (issue: Issue) => void;
}) {
  if (view.issues.length === 0) {
    return null;
  }
  const values = new Map(Object.entries(form.fields));
  for (const line of form.lines) {
    for (const [name, value] of Object.entries(line.values)) {
      values.set(itemPath(line.lineNumber ?? 0, name), value);
    }
  }
  const isEmpty = (path: string) => !values.get(path)?.trim();
  return (
    <section aria-label="Problems and notes">
      <ul className="issues">
        {view.issues.map((issue) => {
          const target = inputFor(issue.field);
          return (
            <li key={issue.id} className={issue.severity === "ERROR" ? "error" : "note"}>
              <div>
                {target ? (
                  <button className="link" onClick={() => focusField(target)}>{labelOf(issue.field)}</button>
                ) : (
                  <strong>{labelOf(issue.field)}</strong>
                )}{" "}
                {describe(issue)}
              </div>
              {issue.canBeConfirmed && issue.severity === "ERROR" && (
                <button className="quiet" disabled={!canEdit} onClick={() => onConfirm(issue)}>
                  {target && isEmpty(target) ? "Leave it empty" : "Matches the PDF"}
                </button>
              )}
            </li>
          );
        })}
      </ul>
    </section>
  );
}

function InvoiceForm({ view, form, disabled, onChange, newKey }: {
  view: InvoiceView;
  form: FormState;
  disabled: boolean;
  onChange: (form: FormState) => void;
  newKey: () => string;
}) {
  const corrections = correctionsByField(view.corrections);
  const issuesOf = (path: string) => view.issues.filter((issue) => inputFor(issue.field) === path);
  const headerField = (field: FieldSpec) => (
    <Field
      key={field.name}
      path={field.name}
      field={field}
      value={form.fields[field.name] ?? ""}
      issues={issuesOf(field.name)}
      correction={corrections.get(field.name)}
      disabled={disabled}
      onChange={(value) => onChange({ ...form, fields: { ...form.fields, [field.name]: value } })}
    />
  );

  const setItem = (key: string, name: string, value: string) =>
    onChange({
      ...form,
      lines: form.lines.map((line) =>
        line.key === key ? { ...line, values: { ...line.values, [name]: value } } : line),
    });

  return (
    <>
      <section className="details" aria-label="Invoice details">{DETAILS.map(headerField)}</section>
      <section aria-label="Items">
        <h2>Items</h2>
        {form.lines.map((line) => (
          <fieldset key={line.key} className="item">
            <legend>{line.lineNumber ?? "New"}</legend>
            {ITEM_FIELDS.map((field) => {
              const path = line.lineNumber === null ? `${line.key}.${field.name}` : itemPath(line.lineNumber, field.name);
              return (
                <Field
                  key={field.name}
                  path={path}
                  field={field}
                  value={line.values[field.name] ?? ""}
                  issues={issuesOf(path)}
                  correction={corrections.get(path)}
                  disabled={disabled}
                  onChange={(value) => setItem(line.key, field.name, value)}
                />
              );
            })}
            <button
              type="button"
              className="icon-button remove"
              disabled={disabled}
              aria-label={`Remove item ${line.lineNumber ?? ""}`.trim()}
              title="Remove this item"
              onClick={() => onChange({ ...form, lines: form.lines.filter((other) => other.key !== line.key) })}
            >
              <Icon name="remove" />
            </button>
          </fieldset>
        ))}
        <button
          type="button"
          className="quiet"
          disabled={disabled}
          onClick={() => onChange({ ...form, lines: [...form.lines, { key: newKey(), lineNumber: null, values: {} }] })}
        >
          <Icon name="plus" /> Add an item
        </button>
      </section>
      <section className="sum" aria-label="Amounts">
        <h2>Amounts</h2>
        {PARTS.map(headerField)}
        {headerField(TOTAL)}
        <SumCheck fields={form.fields} />
      </section>
    </>
  );
}

/** Adds the column while the person types. The server's rules still decide. */
function SumCheck({ fields }: { fields: Record<string, string> }) {
  const total = toPaise(fields.total ?? "");
  const sum = sumOfParts(fields);
  if (total === null) {
    return <p className="sum-check">The parts add up to {rupees(sum)}.</p>;
  }
  const difference = total - sum;
  if (difference === 0) {
    return <p className="sum-check fits">The parts add up to the total.</p>;
  }
  const isRounding = Math.abs(difference) <= ONE_RUPEE && total % ONE_RUPEE === 0 && !toPaise(fields.roundOff ?? "");
  return (
    <p className={isRounding ? "sum-check fits" : "sum-check off"} role="status">
      The parts add up to {rupees(sum)}, which is {rupees(Math.abs(difference))}{" "}
      {difference > 0 ? "less" : "more"} than the total.{isRounding ? " That is normal rounding." : ""}
    </p>
  );
}

function PdfText({ clientId, documentId }: { clientId: number; documentId: number }) {
  const [text, setText] = useState<string | null>(null);
  async function load() {
    if (text === null) {
      try {
        setText((await api.pdfText(clientId, documentId)).text);
      } catch (error) {
        setText((error as Error).message);
      }
    }
  }
  return (
    <details onToggle={(event) => event.currentTarget.open && load()}>
      <summary>Text in the PDF, as the app sees it</summary>
      <pre>{text ?? "Loading…"}</pre>
    </details>
  );
}
