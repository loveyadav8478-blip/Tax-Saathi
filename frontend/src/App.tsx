import { useCallback, useEffect, useRef, useState } from "react";
import { api, type Client, type DocumentItem, type Period } from "./api";
import { Home } from "./Home";
import { InvoiceList } from "./InvoiceList";
import { Review } from "./Review";
import { AddClient, Dialog, OpenMonth } from "./Setup";
import { Sidebar } from "./Sidebar";

export interface Message {
  text: string;
  isError: boolean;
}

/** The address holds the place, so the Back button and a reload work: #/client/month/document */
function readAddress(): (number | null)[] {
  const parts = location.hash.replace(/^#\/?/, "").split("/");
  return [0, 1, 2].map((index) => Number(parts[index]) || null);
}

export function goTo(...ids: (number | null)[]) {
  location.hash = "#/" + ids.filter((id) => id !== null).join("/");
}

const LAST_PLACE = "last-place";

/** The client and month that were open last, so the landing page leads back to them. */
export function lastPlace(): (number | null)[] {
  try {
    return (localStorage.getItem(LAST_PLACE) ?? "").split("/").map((part) => Number(part) || null);
  } catch {
    return [];
  }
}

const REFRESH_MS = 2000;

export function App() {
  const [address, setAddress] = useState(readAddress);
  const [clients, setClients] = useState<Client[] | null>(null);
  const [periods, setPeriods] = useState<Period[] | null>(null);
  const [documents, setDocuments] = useState<DocumentItem[] | null>(null);
  const [message, setMessage] = useState<Message | null>(null);
  const [dialog, setDialog] = useState<"client" | "month" | null>(null);
  const hasUnsavedWork = useRef(false);
  const currentHash = useRef(location.hash);
  const [clientId, periodId, documentId] = address as [number | null, number | null, number | null];

  const show = useCallback((text: string, isError = false) => setMessage(text ? { text, isError } : null), []);
  const showError = useCallback((error: unknown) => {
    setMessage({ text: error instanceof Error ? error.message : String(error), isError: true });
  }, []);

  useEffect(() => {
    const onHashChange = () => {
      if (location.hash === currentHash.current) {
        return;
      }
      if (hasUnsavedWork.current && !confirm("Leave without saving your changes?")) {
        location.hash = currentHash.current;
        return;
      }
      hasUnsavedWork.current = false;
      currentHash.current = location.hash;
      setAddress(readAddress());
    };
    const onUnload = (event: BeforeUnloadEvent) => {
      if (hasUnsavedWork.current) {
        event.preventDefault();
      }
    };
    window.addEventListener("hashchange", onHashChange);
    window.addEventListener("beforeunload", onUnload);
    return () => {
      window.removeEventListener("hashchange", onHashChange);
      window.removeEventListener("beforeunload", onUnload);
    };
  }, []);

  useEffect(() => {
    api.clients().then(setClients, showError);
    // Only once. Later changes come from the forms.
  }, [showError]);

  useEffect(() => {
    if (clientId !== null && periodId !== null) {
      try {
        localStorage.setItem(LAST_PLACE, `${clientId}/${periodId}`);
      } catch {
        // Without storage, the landing page opens the first client.
      }
    }
  }, [clientId, periodId]);

  useEffect(() => {
    setPeriods(null);
    if (clientId === null) {
      return;
    }
    let current = true;
    api.periods(clientId).then((found) => {
      if (!current) {
        return;
      }
      setPeriods(found);
      if (readAddress()[0] === clientId && readAddress()[1] === null && found[0]) {
        goTo(clientId, found[0].id);
      }
    }, (error) => current && showError(error));
    return () => {
      current = false;
    };
  }, [clientId, showError]);

  const refresh = useCallback(async () => {
    if (clientId === null || periodId === null) {
      return;
    }
    const found = await api.documents(clientId, periodId);
    const [client, period] = readAddress();
    // The person may have chosen another month while this was loading.
    if (client === clientId && period === periodId) {
      setDocuments(found);
    }
  }, [clientId, periodId]);

  useEffect(() => {
    setDocuments(null);
    let stopped = false;
    let timer = 0;
    let failed = false;
    const poll = async () => {
      try {
        if (!document.hidden) {
          await refresh();
        }
        if (failed) {
          setMessage(null);
        }
        failed = false;
      } catch (error) {
        if (!stopped && !failed) {
          showError(error);
        }
        failed = true;
      }
      if (!stopped) {
        timer = window.setTimeout(poll, REFRESH_MS);
      }
    };
    poll();
    return () => {
      stopped = true;
      clearTimeout(timer);
    };
  }, [refresh, showError]);

  // Good news goes away by itself. An error stays until it is dismissed.
  useEffect(() => {
    if (message && !message.isError) {
      const timer = setTimeout(() => setMessage(null), 6000);
      return () => clearTimeout(timer);
    }
  }, [message]);

  const setUnsaved = useCallback((unsaved: boolean) => {
    hasUnsavedWork.current = unsaved;
  }, []);

  const client = clients?.find((item) => item.id === clientId);
  const period = periods?.find((item) => item.id === periodId);
  const openDocument = documents?.find((item) => item.id === documentId);

  const addClient = (added: Client) => {
    setClients((known) => [...(known ?? []), added].sort((a, b) => a.name.localeCompare(b.name)));
    setDialog(null);
    goTo(added.id);
  };
  const addPeriod = (opened: Period) => {
    setPeriods((known) => [opened, ...(known ?? [])].sort((a, b) => b.period.localeCompare(a.period)));
    setDialog(null);
    goTo(clientId, opened.id);
  };

  return (
    <div className="app">
      {documentId ? (
        client && period && openDocument ? (
          <Review
            key={documentId}
            client={client}
            period={period}
            item={openDocument}
            documents={documents!}
            refresh={refresh}
            setUnsaved={setUnsaved}
            show={show}
          />
        ) : (
          <p className="alone">
            {documents && !openDocument
              ? <>This month has no such invoice. <a href={`#/${clientId}/${periodId}`}>Go to the list</a></>
              : "Loading…"}
          </p>
        )
      ) : clientId === null ? (
        <Home clients={clients} onAddClient={() => setDialog("client")} />
      ) : clients && (
        <div className="book">
          <Sidebar
            clients={clients}
            periods={periods}
            clientId={clientId}
            periodId={periodId}
            onAddClient={() => setDialog("client")}
            onOpenMonth={() => setDialog("month")}
          />
          {client && period ? (
            <InvoiceList
              key={`${clientId}/${periodId}`}
              client={client}
              period={period}
              documents={documents}
              refresh={refresh}
              show={show}
              showError={showError}
            />
          ) : client && periods?.length === 0 ? (
            <main className="welcome" tabIndex={-1}>
              <h1>Open the first month for {client.name}</h1>
              <p>Choose the month in which these purchases are claimed.</p>
              <OpenMonth clientId={client.id} onOpened={addPeriod} showError={showError} />
            </main>
          ) : (
            <main className="month" tabIndex={-1} />
          )}
        </div>
      )}
      {dialog === "client" && (
        <Dialog title="Add a client" onClose={() => setDialog(null)}>
          <p className="hint">The GSTIN shows the app which invoices are really theirs.</p>
          <AddClient onAdded={addClient} showError={showError} />
        </Dialog>
      )}
      {dialog === "month" && clientId !== null && (
        <Dialog title="Open a month" onClose={() => setDialog(null)}>
          <OpenMonth clientId={clientId} onOpened={addPeriod} showError={showError} />
        </Dialog>
      )}
      <MessageBar message={message} onDismiss={() => setMessage(null)} />
    </div>
  );
}

/** A popover, because only that can stand above an open dialog. */
function MessageBar({ message, onDismiss }: { message: Message | null; onDismiss: () => void }) {
  const bar = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (message) {
      // Hiding it first moves it above a dialog that has opened since.
      bar.current!.hidePopover();
      bar.current!.showPopover();
    }
  }, [message]);
  return message && (
    <div
      ref={bar}
      popover="manual"
      className={message.isError ? "message message-error" : "message"}
      role={message.isError ? "alert" : "status"}
    >
      <span>{message.text}</span>
      <button type="button" onClick={onDismiss}>Dismiss</button>
    </div>
  );
}
