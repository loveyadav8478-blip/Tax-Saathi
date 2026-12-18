import { useState } from "react";
import type { Client, Period } from "./api";
import { goTo } from "./App";
import { Icon } from "./icons";
import { monthName } from "./Setup";

interface Props {
  clients: Client[];
  periods: Period[] | null;
  clientId: number | null;
  periodId: number | null;
  onAddClient: () => void;
  onOpenMonth: () => void;
}

const MANY_CLIENTS = 8;

/** The spine of the book: every client, and the months of the open one. */
export function Sidebar({ clients, periods, clientId, periodId, onAddClient, onOpenMonth }: Props) {
  const [search, setSearch] = useState("");
  const wanted = search.trim().toLowerCase();
  const visible = clients.filter(
    (client) => client.id === clientId || (client.name + client.gstin).toLowerCase().includes(wanted),
  );
  return (
    <aside className="spine">
      <button type="button" className="skip" onClick={() => document.querySelector("main")?.focus()}>
        Skip to the invoices
      </button>
      <a className="brand" href="#/">Tax Saathi</a>

      <div className="spine-selects">
        <label>
          <span className="hidden">Client</span>
          <select value={clientId ?? ""} onChange={(event) => goTo(Number(event.target.value))}>
            {clients.map((client) => <option key={client.id} value={client.id}>{client.name}</option>)}
          </select>
        </label>
        {periods && periods.length > 0 && (
          <label>
            <span className="hidden">Month</span>
            <select value={periodId ?? ""} onChange={(event) => goTo(clientId, Number(event.target.value))}>
              {periods.map((period) => <option key={period.id} value={period.id}>{monthName(period.period)}</option>)}
            </select>
          </label>
        )}
        {clientId !== null && <button type="button" onClick={onOpenMonth}><Icon name="plus" /> Open a month</button>}
      </div>

      <nav aria-label="Clients and months">
        {clients.length > MANY_CLIENTS && (
          <input
            type="search"
            placeholder="Find a client"
            aria-label="Find a client"
            value={search}
            onChange={(event) => setSearch(event.target.value)}
          />
        )}
        <ul className="clients">
          {visible.map((client) => (
            <li key={client.id}>
              <a href={`#/${client.id}`} aria-current={client.id === clientId ? "true" : undefined} title={client.gstin}>
                {client.name}
              </a>
              {client.id === clientId && (
                <ul className="months">
                  {periods?.map((period) => (
                    <li key={period.id}>
                      <a
                        href={`#/${client.id}/${period.id}`}
                        aria-current={period.id === periodId ? "page" : undefined}
                      >
                        {monthName(period.period)}
                      </a>
                    </li>
                  ))}
                  <li><button type="button" onClick={onOpenMonth}><Icon name="plus" /> Open a month</button></li>
                </ul>
              )}
            </li>
          ))}
        </ul>
      </nav>
      <button type="button" className="add-client" onClick={onAddClient}><Icon name="plus" /> Add a client</button>
    </aside>
  );
}
