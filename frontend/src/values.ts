import type { Correction, DocumentItem, InvoiceEdit, InvoiceView, Issue } from "./api";

export type FieldKind = "text" | "gstin" | "date" | "state" | "number";

export interface FieldSpec {
  name: string;
  label: string;
  kind: FieldKind;
  /** Digits after the decimal point when an amount is shown. */
  decimals?: number;
}

export const DETAILS: FieldSpec[] = [
  { name: "supplierName", label: "Supplier", kind: "text" },
  { name: "supplierGstin", label: "Supplier GSTIN", kind: "gstin" },
  { name: "buyerGstin", label: "Buyer GSTIN", kind: "gstin" },
  { name: "invoiceNumber", label: "Invoice number", kind: "text" },
  { name: "invoiceDate", label: "Invoice date (DD/MM/YYYY)", kind: "date" },
  { name: "placeOfSupply", label: "Place of supply", kind: "state" },
];

/** The parts of the total, in the order in which they are added. */
export const PARTS: FieldSpec[] = [
  { name: "taxableValue", label: "Taxable value", kind: "number", decimals: 2 },
  { name: "cgst", label: "CGST", kind: "number", decimals: 2 },
  { name: "sgst", label: "SGST", kind: "number", decimals: 2 },
  { name: "igst", label: "IGST", kind: "number", decimals: 2 },
  { name: "cess", label: "Cess", kind: "number", decimals: 2 },
  { name: "roundOff", label: "Round off", kind: "number", decimals: 2 },
];

export const TOTAL: FieldSpec = { name: "total", label: "Invoice total", kind: "number", decimals: 2 };

export const ITEM_FIELDS: FieldSpec[] = [
  { name: "description", label: "Description", kind: "text" },
  { name: "hsnSac", label: "HSN", kind: "text" },
  { name: "quantity", label: "Qty", kind: "number" },
  { name: "rate", label: "Rate", kind: "number" },
  { name: "taxableValue", label: "Taxable", kind: "number", decimals: 2 },
  { name: "gstRate", label: "GST %", kind: "number" },
  { name: "cgst", label: "CGST", kind: "number", decimals: 2 },
  { name: "sgst", label: "SGST", kind: "number", decimals: 2 },
  { name: "igst", label: "IGST", kind: "number", decimals: 2 },
];

export const HEADER_FIELDS = [...DETAILS, ...PARTS, TOTAL];

/** What the person sees and types. Everything is text until it is saved. */
export interface FormLine {
  /** Stays the same while the screen is open, also for items that are not saved yet. */
  key: string;
  lineNumber: number | null;
  values: Record<string, string>;
}

export interface FormState {
  fields: Record<string, string>;
  lines: FormLine[];
}

/** Reads 05/11/2026 as 5 November, the Indian way. Returns the ISO date, or null when there is no such day. */
export function parseDate(text: string): string | null {
  const parts = /^\s*(\d{1,2})[-/. ](\d{1,2})[-/. ](\d{4})\s*$/.exec(text);
  if (!parts) {
    return null;
  }
  const iso = `${parts[3]}-${parts[2]!.padStart(2, "0")}-${parts[1]!.padStart(2, "0")}`;
  const date = new Date(iso + "T00:00:00Z");
  return !Number.isNaN(date.getTime()) && date.toISOString().startsWith(iso) ? iso : null;
}

function shownDate(iso: string): string {
  return iso.split("-").reverse().join("/");
}

/** Spells the month, so nobody takes 05/11 for 11 May. */
export function longDate(text: string): string | null {
  const iso = parseDate(text);
  return iso && new Date(iso + "T00:00:00Z").toLocaleDateString("en-IN", { dateStyle: "long", timeZone: "UTC" });
}

function shown(field: FieldSpec, value: string | number | null | undefined): string {
  if (value === null || value === undefined) {
    return "";
  }
  if (field.kind === "date") {
    return shownDate(String(value));
  }
  if (field.kind !== "number" || typeof value !== "number") {
    return String(value);
  }
  return field.decimals === undefined ? String(value) : value.toFixed(field.decimals);
}

export function toForm(view: InvoiceView): FormState {
  const read = (specs: FieldSpec[], values: Record<string, string | number | null>) =>
    Object.fromEntries(specs.map((field) => [field.name, shown(field, values[field.name])]));
  return {
    fields: read(HEADER_FIELDS, view.invoice),
    lines: view.lines.map((line) => ({
      key: "saved-" + line.lineNumber,
      lineNumber: line.lineNumber,
      values: read(ITEM_FIELDS, line),
    })),
  };
}

/** Accepts "₹1,23,456.50" and "-0.40". Returns null for anything that is not one number. */
export function cleanNumber(text: string): string | null {
  const plain = text.replace(/^\s*(₹|rs\.?|inr)/i, "").replace(/[\s,]/g, "");
  return /^[+-]?(\d+(\.\d*)?|\.\d+)$/.test(plain) ? plain : null;
}

export function problemWith(field: FieldSpec, text: string): string | null {
  if (text.trim() === "") {
    return null;
  }
  if (field.kind === "number" && cleanNumber(text) === null) {
    return "This is not a number.";
  }
  if (field.kind === "date" && parseDate(text) === null) {
    return "Type the date as DD/MM/YYYY.";
  }
  return null;
}

export function hasTypingProblem(form: FormState): boolean {
  return (
    HEADER_FIELDS.some((field) => problemWith(field, form.fields[field.name] ?? "")) ||
    form.lines.some((line) => ITEM_FIELDS.some((field) => problemWith(field, line.values[field.name] ?? "")))
  );
}

/** Numbers travel as text, because a JavaScript number can change the last digit. */
export function toEdit(form: FormState, version: number, checkedIssues: number[]): InvoiceEdit {
  const write = (specs: FieldSpec[], values: Record<string, string>) =>
    Object.fromEntries(
      specs.map((field) => {
        const text = (values[field.name] ?? "").trim();
        if (text === "") {
          return [field.name, null];
        }
        if (field.kind === "number") {
          return [field.name, cleanNumber(text)];
        }
        return [field.name, field.kind === "date" ? parseDate(text) : text];
      }),
    );
  return {
    version,
    invoice: write(HEADER_FIELDS, form.fields),
    lines: form.lines.map((line) => ({ lineNumber: line.lineNumber, ...write(ITEM_FIELDS, line.values) })),
    checkedIssues,
  };
}

/** Whole paise, so that sums are exact. Returns null when the text is empty or not a number. */
export function toPaise(text: string): number | null {
  const plain = cleanNumber(text);
  return plain === null ? null : Math.round(Number(plain) * 100);
}

/** Adds the parts as they stand. An empty part counts as zero. */
export function sumOfParts(fields: Record<string, string>): number {
  return PARTS.reduce((sum, part) => sum + (toPaise(fields[part.name] ?? "") ?? 0), 0);
}

export function rupees(paise: number): string {
  return (paise / 100).toLocaleString("en-IN", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

const ITEM_PATH = /^lines\[(\d+)\](?:\.(.+))?$/;

export function itemPath(lineNumber: number, name: string): string {
  return `lines[${lineNumber}].${name}`;
}

export function labelOf(path: string): string {
  const item = ITEM_PATH.exec(path);
  if (item) {
    const name = item[2];
    const label = name === "tax" ? "tax" : ITEM_FIELDS.find((field) => field.name === name)?.label;
    return `Item ${item[1]}` + (label ? `, ${label}` : "");
  }
  const special: Record<string, string> = {
    lines: "Items", tax: "Tax", header: "Invoice details", invoiceDate: "Invoice date",
  };
  return special[path] ?? HEADER_FIELDS.find((field) => field.name === path)?.label ?? path;
}

/** The input that a click on an issue should open. Null when the issue is not about one field. */
export function inputFor(path: string): string | null {
  if (path === "tax") {
    return "cgst";
  }
  const item = ITEM_PATH.exec(path);
  if (item) {
    return itemPath(Number(item[1]), item[2] === undefined ? "description" : item[2] === "tax" ? "gstRate" : item[2]);
  }
  return HEADER_FIELDS.some((field) => field.name === path) ? path : null;
}

export function describe(issue: Issue): string {
  const found = issue.actual ? ` The app found “${issue.actual}”.` : "";
  switch (issue.ruleCode) {
    case "CORRECTED_BY_RULE":
      return `The app set this to ${issue.expected}, the only value that makes the numbers agree.`
        + (issue.actual ? ` The model read “${issue.actual}”.` : " The model found nothing.");
    case "DUPLICATE":
      return `${issue.actual}.`;
    case "NOT_IN_DOCUMENT":
      return `“${issue.actual}” is not printed in the PDF.`;
    case "MISSING_VALUE":
      return "This is missing.";
    case "MODEL_ANSWER":
      return "The model gave no usable answer for this part. Type the values from the PDF.";
    default:
      return `Expected ${issue.expected}.` + found;
  }
}

export function correctionsByField(corrections: Correction[]): Map<string, Correction> {
  return new Map(
    corrections.map((correction) => [
      correction.field,
      correction.field === "invoiceDate" && correction.aiValue
        ? { ...correction, aiValue: shownDate(correction.aiValue) }
        : correction,
    ]),
  );
}

const ORDER = ["NEEDS_REVIEW", "CLEAN", "EXTRACTING", "QUEUED", "UPLOADED", "UNSUPPORTED", "LEFT_OUT", "APPROVED", "EXPORTED"];

/** Work first: the invoices with the most problems, then the clean ones that wait for approval. */
export function inWorkOrder(documents: DocumentItem[]): DocumentItem[] {
  return [...documents].sort(
    (a, b) =>
      ORDER.indexOf(a.status) - ORDER.indexOf(b.status) ||
      b.errorCount - a.errorCount ||
      a.id - b.id,
  );
}

export type SortKey = "supplier" | "number" | "date" | "gst" | "total" | "status";

/** Without a key, the order of the work. Unknown values come last in both directions. */
export function inOrder(documents: DocumentItem[], key: SortKey | null, descending: boolean): DocumentItem[] {
  const work = inWorkOrder(documents);
  if (key === null || key === "status") {
    return descending ? work.reverse() : work;
  }
  const valueOf = (item: DocumentItem): string | number | null => {
    switch (key) {
      case "supplier":
        return item.supplierName ?? item.filename;
      case "number":
        return item.invoiceNumber;
      case "date":
        return item.invoiceDate;
      default:
        return item[key];
    }
  };
  return work.sort((a, b) => {
    const x = valueOf(a);
    const y = valueOf(b);
    if (x === null || y === null) {
      return Number(x === null) - Number(y === null);
    }
    const order = typeof x === "number" && typeof y === "number"
      ? x - y : String(x).localeCompare(String(y), "en-IN", { numeric: true });
    return descending ? -order : order;
  });
}

export function matches(item: DocumentItem, search: string): boolean {
  const text = [item.supplierName, item.invoiceNumber, item.filename].join(" ").toLowerCase();
  return search.toLowerCase().split(/\s+/).every((word) => text.includes(word));
}

/** Amounts arrive as rupees. Each becomes whole paise before it is added, so a sum is exact. */
export function sumInPaise(amounts: (number | null)[]): number {
  return amounts.reduce<number>((sum, amount) => sum + Math.round((amount ?? 0) * 100), 0);
}

/** 5 Nov 2026, so nobody takes 05/11 for 11 May. */
export function shortDate(iso: string): string {
  return new Date(iso + "T00:00:00Z").toLocaleDateString("en-IN", { dateStyle: "medium", timeZone: "UTC" });
}

/** The next invoice that waits for a person, going round to the start of the list. */
export function nextToReview(documents: DocumentItem[], currentId: number): DocumentItem | null {
  const ordered = inWorkOrder(documents);
  const position = ordered.findIndex((item) => item.id === currentId);
  const rest = [...ordered.slice(position + 1), ...ordered.slice(0, Math.max(position, 0))];
  return rest.find((item) => item.status === "NEEDS_REVIEW" || item.status === "CLEAN") ?? null;
}
