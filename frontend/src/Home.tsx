import type { Client } from "./api";
import { goTo, lastPlace } from "./App";
import { Icon } from "./icons";

/** The cover of the book: what the app does, and the way in. */
export function Home({ clients, onAddClient }: { clients: Client[] | null; onAddClient: () => void }) {
  const open = () => {
    const [clientId, periodId] = lastPlace();
    const known = clients!.find((client) => client.id === clientId);
    goTo(known?.id ?? clients![0]!.id, known ? periodId! : null);
  };
  return (
    <main className="home">
      <section className="cover">
        <p className="brand">Tax Saathi</p>
        <div className="cover-text">
          <h1>Check every purchase before it reaches the books</h1>
          <p>
            Drop in a month of supplier PDFs. This computer reads them, GST rules check every figure, and you approve
            what is right.
          </p>
          <div className="buttons">
            {clients === null ? null : clients.length === 0 ? (
              <button type="button" onClick={onAddClient}>Add your first client</button>
            ) : (
              <>
                <button type="button" onClick={open}>Open the books <Icon name="forward" /></button>
                <button type="button" className="on-cloth" onClick={onAddClient}>Add a client</button>
              </>
            )}
          </div>
        </div>
        <CheckedInvoice />
      </section>

      <section className="steps" aria-labelledby="steps-title">
        <h2 id="steps-title">A month, from PDFs to register</h2>
        <ol>
          <li>
            <h3>Drop the PDFs</h3>
            <p>All of them at once. The app reads one after another while you do something else.</p>
          </li>
          <li>
            <h3>Look at what is flagged</h3>
            <p>Each problem names the figure and what was expected, with the PDF beside it.</p>
          </li>
          <li>
            <h3>Export the register</h3>
            <p>Approved invoices go into one Excel file, with CGST, SGST and IGST in their own columns.</p>
          </li>
        </ol>
      </section>

      {clients && clients.length > 0 && (
        <section className="home-clients" aria-labelledby="clients-title">
          <h2 id="clients-title">Your clients</h2>
          <ul>
            {clients.map((client) => (
              <li key={client.id}>
                <a href={`#/${client.id}`}><strong>{client.name}</strong> <span>{client.gstin}</span></a>
              </li>
            ))}
          </ul>
        </section>
      )}

      <p className="stays-here">
        Invoices stay on this computer. You can switch the internet off and the app still works.
      </p>
    </main>
  );
}

const ITEMS = [
  { name: "Steel shelf, 5 tier", quantity: 4, rate: "2,150.00", value: "8,600.00", isRight: true },
  { name: "Storage crate, 45 litre", quantity: 12, rate: "385.00", value: "4,620.00", isRight: true },
  { name: "Label printer", quantity: 3, rate: "6,450.00", value: "12,900.00", isRight: false },
];

/** An invented invoice, marked the way the app marks one. */
function CheckedInvoice() {
  return (
    <figure className="paper">
      <div className="paper-head">
        <strong>Example Storage Supplies</strong>
        <span>Tax invoice ESS/412</span>
      </div>
      <table>
        <thead>
          <tr><th scope="col">Item</th><th scope="col">Qty</th><th scope="col">Rate</th><th scope="col">Value</th><td /></tr>
        </thead>
        <tbody>
          {ITEMS.map((item) => (
            <tr key={item.name} className={item.isRight ? "right" : "wrong"}>
              <th scope="row">{item.name}</th>
              <td>{item.quantity}</td>
              <td>{item.rate}</td>
              <td><span>{item.value}</span></td>
              <td className="mark"><Icon name={item.isRight ? "check" : "remove"} /></td>
            </tr>
          ))}
        </tbody>
      </table>
      <figcaption>
        <strong>Label printer, value</strong> 3 × 6,450.00 is 19,350.00, but the invoice says 12,900.00.
      </figcaption>
    </figure>
  );
}
