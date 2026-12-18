import { useEffect, useRef, type FormEvent, type ReactNode } from "react";
import { api, type Client, type Period } from "./api";

export function monthName(period: string): string {
  const [year, month] = period.split("-").map(Number);
  return new Date(year!, month! - 1).toLocaleDateString("en-IN", { month: "long", year: "numeric" });
}

export function AddClient({ onAdded, showError }: {
  onAdded: (client: Client) => void;
  showError: (error: unknown) => void;
}) {
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    try {
      onAdded(await api.addClient(String(form.get("name")), String(form.get("gstin"))));
    } catch (error) {
      showError(error);
    }
  }
  return (
    <form className="setup" onSubmit={submit}>
      <label className="field">
        <span className="label">Client’s name</span>
        <input name="name" required maxLength={200} autoFocus autoComplete="off" />
      </label>
      <label className="field">
        <span className="label">GSTIN</span>
        <input name="gstin" required maxLength={15} autoComplete="off" spellCheck={false} />
      </label>
      <button>Add client</button>
    </form>
  );
}

export function OpenMonth({ clientId, onOpened, showError }: {
  clientId: number;
  onOpened: (period: Period) => void;
  showError: (error: unknown) => void;
}) {
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    try {
      onOpened(await api.openPeriod(clientId, `${form.get("year")}-${form.get("month")}`));
    } catch (error) {
      showError(error);
    }
  }
  return (
    <form className="setup" onSubmit={submit}>
      <label className="field">
        <span className="label">Month</span>
        <select name="month" autoFocus defaultValue={String(new Date().getMonth() + 1).padStart(2, "0")}>
          {Array.from({ length: 12 }, (_, index) => (
            <option key={index} value={String(index + 1).padStart(2, "0")}>
              {new Date(2026, index).toLocaleDateString("en-IN", { month: "long" })}
            </option>
          ))}
        </select>
      </label>
      <label className="field">
        <span className="label">Year</span>
        <input name="year" required pattern="20[0-9]{2}" inputMode="numeric" defaultValue={new Date().getFullYear()} />
      </label>
      <button>Open month</button>
    </form>
  );
}

/** The browser's own dialog keeps the focus inside and closes with Escape. */
export function Dialog({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => dialog.current?.showModal(), []);
  return (
    <dialog ref={dialog} aria-label={title} onClose={onClose}>
      <h2>{title}</h2>
      {children}
      <button type="button" className="quiet" onClick={() => dialog.current?.close()}>Cancel</button>
    </dialog>
  );
}
