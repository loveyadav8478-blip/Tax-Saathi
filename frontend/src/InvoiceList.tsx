import { useEffect, useRef, useState, type ReactNode } from "react";
import { api, type Client, type DocumentItem, type Period } from "./api";
import { goTo } from "./App";
import { Icon } from "./icons";
import { RowMenu, type Action } from "./RowMenu";
import { monthName } from "./Setup";
import { GROUPS, isApproved, STATUS_NAMES, toneOf } from "./status";
import { inOrder, matches, rupees, shortDate, sumInPaise, type SortKey } from "./values";

interface Props {
  client: Client;
  period: Period;
  documents: DocumentItem[] | null;
  refresh: () => Promise<void>;
  show: (text: string) => void;
  showError: (error: unknown) => void;
}

interface Sort {
  key: SortKey;
  descending: boolean;
}

function count(number: number, one: string, many: string): string {
  return number === 0 ? "" : `${number} ${number === 1 ? one : many}`;
}

function noteFor(item: DocumentItem): string {
  if (item.status === "LEFT_OUT") {
    return "Not in the books";
  }
  return (
    item.unsupportedReason ??
    item.lastError ??
    [count(item.errorCount, "problem", "problems"), count(item.warningCount, "note", "notes")]
      .filter(Boolean)
      .join(", ")
  );
}

export function InvoiceList({ client, period, documents, refresh, show, showError }: Props) {
  const [filter, setFilter] = useState<string | null>(null);
  const [search, setSearch] = useState("");
  const [sort, setSort] = useState<Sort | null>(null);
  const [busy, setBusy] = useState<"upload" | "export" | null>(null);
  const fileInput = useRef<HTMLInputElement>(null);
  const canUpload = busy === null && period.status === "OPEN";

  async function upload(files: FileList | null) {
    if (!files || files.length === 0) {
      return;
    }
    setBusy("upload");
    try {
      const results = await api.upload(client.id, period.id, files);
      const added = results.filter((result) => result.outcome === "QUEUED").length;
      const repeated = results
        .filter((result) => result.outcome === "ALREADY_UPLOADED")
        .map((result) => `${result.filename} was already uploaded in ${monthName(result.period)}.`);
      show([added > 0 ? `${count(added, "file", "files")} uploaded.` : "", ...repeated].filter(Boolean).join(" "));
      await refresh();
    } catch (error) {
      showError(error);
    } finally {
      setBusy(null);
      fileInput.current!.value = "";
    }
  }

  async function change(request: Promise<unknown>) {
    try {
      await request;
      await refresh();
    } catch (error) {
      showError(error);
    }
  }

  async function exportMonth() {
    const open = documents!.filter((item) => item.status === "CLEAN" || item.status === "NEEDS_REVIEW").length;
    const question = "Exported invoices can no longer be changed."
      + (open > 0 ? ` ${count(open, "invoice is", "invoices are")} not approved and will not be in the register.` : "")
      + " Export now?";
    if (documents!.some((item) => item.status === "APPROVED") && !confirm(question)) {
      return;
    }
    setBusy("export");
    try {
      show(`Saved “${await api.exportMonth(client.id, period.id)}” to your downloads.`);
      await refresh();
    } catch (error) {
      showError(error);
    } finally {
      setBusy(null);
    }
  }

  function actionsFor(item: DocumentItem): Action[] {
    if (item.status === "LEFT_OUT") {
      return [{ label: "Put back", run: () => change(api.putBack(client.id, item.id)) }];
    }
    if (["CLEAN", "NEEDS_REVIEW", "UNSUPPORTED"].includes(item.status)) {
      return [
        { label: "Read again", run: () => change(api.reprocess(client.id, item.id)) },
        { label: "Leave out", run: () => change(api.leaveOut(client.id, item.id)) },
      ];
    }
    return [];
  }

  const group = GROUPS.find((item) => item.name === filter);
  const visible = inOrder(documents ?? [], sort?.key ?? null, sort?.descending ?? false)
    .filter((item) => (!group || group.statuses.includes(item.status)) && matches(item, search));
  // A file that is left out or cannot be read is not in the books, so it is not in the sum either.
  const counted = visible.filter((item) => !["LEFT_OUT", "UNSUPPORTED"].includes(item.status));
  const approved = (documents ?? []).filter(isApproved);

  return (
    <main className="month" tabIndex={-1}>
      <DropTarget disabled={!canUpload} onDrop={upload} />
      <header className="month-head">
        <div>
          <p className="month-client">{client.name} <span>{client.gstin}</span></p>
          <h1>{monthName(period.period)}</h1>
        </div>
        <div className="buttons">
          <input
            ref={fileInput}
            type="file"
            multiple
            accept="application/pdf,.pdf"
            hidden
            aria-label="Invoice PDFs"
            onChange={(event) => upload(event.target.files)}
          />
          <button
            type="button"
            className="secondary"
            disabled={busy !== null || approved.length === 0}
            onClick={exportMonth}
          >
            <Icon name="export" /> {busy === "export" ? "Exporting…" : "Export to Excel"}
          </button>
          <button type="button" disabled={!canUpload} onClick={() => fileInput.current!.click()}>
            <Icon name="upload" /> {busy === "upload" ? "Uploading…" : "Upload PDFs"}
          </button>
        </div>
      </header>

      {!documents ? (
        <Skeleton />
      ) : documents.length === 0 ? (
        <div className="first-upload">
          <h2>No invoices in this month yet</h2>
          <p>Drop the suppliers’ PDFs here. The app reads them one by one and checks every value.</p>
          <button type="button" disabled={!canUpload} onClick={() => fileInput.current!.click()}>Choose PDFs</button>
        </div>
      ) : (
        <>
          <Progress documents={documents} approved={approved} filter={filter} onFilter={setFilter} />
          <div className="list-tools">
            <label className="search">
              <Icon name="search" />
              <input
                type="search"
                placeholder="Supplier, invoice number or file"
                aria-label="Search the invoices"
                value={search}
                onChange={(event) => setSearch(event.target.value)}
              />
            </label>
          </div>
          {visible.length === 0 ? (
            <p className="empty">
              No invoice matches.{" "}
              <button type="button" className="link" onClick={() => { setSearch(""); setFilter(null); }}>
                Show all {documents.length}
              </button>
            </p>
          ) : (
            <table className="documents">
              <caption className="hidden">Invoices of {monthName(period.period)}</caption>
              <thead>
                <tr>
                  <SortHeader name="supplier" sort={sort} onSort={setSort}>Supplier</SortHeader>
                  <SortHeader name="number" sort={sort} onSort={setSort} className="wide">Invoice number</SortHeader>
                  <SortHeader name="date" sort={sort} onSort={setSort} className="wide">Date</SortHeader>
                  <SortHeader name="gst" sort={sort} onSort={setSort} className="number wide">GST (₹)</SortHeader>
                  <SortHeader name="total" sort={sort} onSort={setSort} className="number">Total (₹)</SortHeader>
                  <SortHeader name="status" sort={sort} onSort={setSort} className="state">Status</SortHeader>
                  <th scope="col"><span className="hidden">Actions</span></th>
                </tr>
              </thead>
              <tbody>
                {visible.map((item) => {
                  const actions = actionsFor(item);
                  const isCounted = counted.includes(item);
                  return (
                    <tr key={item.id} className={isCounted ? "" : "not-counted"}
                      onClick={() => goTo(client.id, period.id, item.id)}>
                      <td className="who">
                        <a href={`#/${client.id}/${period.id}/${item.id}`} onClick={(event) => event.stopPropagation()}>
                          {item.supplierName ?? item.filename}
                        </a>
                        {item.supplierName && <span className="file" title={item.filename}>{item.filename}</span>}
                      </td>
                      <td className="wide">{item.invoiceNumber}</td>
                      <td className="wide">{item.invoiceDate && shortDate(item.invoiceDate)}</td>
                      <td className="number wide" data-part-of={isCounted ? "gst" : undefined}>
                        {item.gst !== null && rupees(sumInPaise([item.gst]))}
                      </td>
                      <td className="number" data-part-of={isCounted ? "total" : undefined}>
                        {item.total !== null && rupees(sumInPaise([item.total]))}
                      </td>
                      <td className="state">
                        <span className={`status status-${item.status} ${toneOf(item.status)}`}>{STATUS_NAMES[item.status]}</span>
                        <span className="note">{noteFor(item)}</span>
                      </td>
                      <td className="actions" onClick={(event) => event.stopPropagation()}>
                        {actions.length > 0 && (
                          <RowMenu label={`Actions for ${item.filename}`} actions={actions} />
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
              <tfoot>
                <tr>
                  <th scope="row">{count(counted.length, "invoice", "invoices") || "No invoices"}</th>
                  <td className="wide" />
                  <td className="wide" />
                  <td className="number wide" data-total-of="gst">{rupees(sumInPaise(counted.map((item) => item.gst)))}</td>
                  <td className="number" data-total-of="total">{rupees(sumInPaise(counted.map((item) => item.total)))}</td>
                  <td className="state" />
                  <td />
                </tr>
              </tfoot>
            </table>
          )}
        </>
      )}
    </main>
  );
}

/** How far the month is: one bar for all its files, and the same groups as filters below it. */
function Progress({ documents, approved, filter, onFilter }: {
  documents: DocumentItem[];
  approved: DocumentItem[];
  filter: string | null;
  onFilter: (name: string | null) => void;
}) {
  const groups = GROUPS.map((group) => ({
    ...group,
    size: documents.filter((item) => group.statuses.includes(item.status)).length,
  })).filter((group) => group.size > 0);
  const gst = sumInPaise(approved.map((item) => item.gst));
  return (
    <section className="progress" aria-label="Progress of the month">
      <p className="credit">
        <strong>₹{rupees(gst)}</strong>{" "}
        GST in {approved.length === 0 ? "approved invoices so far" : count(approved.length, "approved invoice", "approved invoices")}
      </p>
      <div className="bar" aria-hidden="true">
        {groups.map((group) => <span key={group.name} className={group.tone} style={{ flexGrow: group.size }} />)}
      </div>
      <div className="filters" role="group" aria-label="Show">
        <button type="button" className="filter" aria-pressed={filter === null} onClick={() => onFilter(null)}>
          All <span className="count">{documents.length}</span>
        </button>
        {groups.map((group) => (
          <button
            key={group.name}
            type="button"
            className={`filter ${group.tone}`}
            aria-pressed={filter === group.name}
            onClick={() => onFilter(filter === group.name ? null : group.name)}
          >
            {group.name} <span className="count">{group.size}</span>
          </button>
        ))}
      </div>
    </section>
  );
}

/** First click sorts, the second turns it round, the third goes back to the order of the work. */
function SortHeader({ name, sort, onSort, className, children }: {
  name: SortKey;
  sort: Sort | null;
  onSort: (sort: Sort | null) => void;
  className?: string;
  children: ReactNode;
}) {
  const active = sort?.key === name ? sort : null;
  const startsDescending = name === "gst" || name === "total" || name === "date";
  return (
    <th scope="col" className={className} aria-sort={active ? (active.descending ? "descending" : "ascending") : undefined}>
      <button
        type="button"
        onClick={() => onSort(
          !active ? { key: name, descending: startsDescending }
            : active.descending === startsDescending ? { key: name, descending: !startsDescending } : null,
        )}
      >
        {children}
        <span className="sort-mark" aria-hidden="true">{active ? (active.descending ? "↓" : "↑") : ""}</span>
      </button>
    </th>
  );
}

/** Shaped like the list that follows, so nothing jumps. */
function Skeleton() {
  return (
    <div className="skeleton" role="status" aria-label="Loading the invoices">
      {Array.from({ length: 6 }, (_, index) => <span key={index} />)}
    </div>
  );
}

/** Takes files that are dropped anywhere on the page. */
function DropTarget({ disabled, onDrop }: { disabled: boolean; onDrop: (files: FileList) => void }) {
  const [isOver, setIsOver] = useState(false);
  const latest = useRef({ disabled, onDrop });
  latest.current = { disabled, onDrop };
  useEffect(() => {
    const holdsFiles = (event: DragEvent) => event.dataTransfer?.types.includes("Files") ?? false;
    const onDragOver = (event: DragEvent) => {
      if (holdsFiles(event)) {
        // Without this, the browser would leave the app and open the file.
        event.preventDefault();
        setIsOver(!latest.current.disabled);
      }
    };
    const onDragLeave = (event: DragEvent) => {
      if (event.relatedTarget === null) {
        setIsOver(false);
      }
    };
    const onDropFiles = (event: DragEvent) => {
      if (holdsFiles(event)) {
        event.preventDefault();
        setIsOver(false);
        if (!latest.current.disabled) {
          latest.current.onDrop(event.dataTransfer!.files);
        }
      }
    };
    window.addEventListener("dragover", onDragOver);
    window.addEventListener("dragleave", onDragLeave);
    window.addEventListener("drop", onDropFiles);
    return () => {
      window.removeEventListener("dragover", onDragOver);
      window.removeEventListener("dragleave", onDragLeave);
      window.removeEventListener("drop", onDropFiles);
    };
  }, []);
  return isOver ? <div className="drop-here"><p>Drop the PDFs to upload them</p></div> : null;
}
