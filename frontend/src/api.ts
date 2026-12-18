export interface Client {
  id: number;
  name: string;
  gstin: string;
}

export interface Period {
  id: number;
  period: string;
  status: "OPEN" | "LOCKED";
}

export type Status =
  | "UPLOADED"
  | "QUEUED"
  | "EXTRACTING"
  | "CLEAN"
  | "NEEDS_REVIEW"
  | "UNSUPPORTED"
  | "LEFT_OUT"
  | "APPROVED"
  | "EXPORTED";

export interface DocumentItem {
  id: number;
  filename: string;
  status: Status;
  pageCount: number | null;
  unsupportedReason: string | null;
  lastError: string | null;
  invoiceId: number | null;
  supplierName: string | null;
  invoiceNumber: string | null;
  invoiceDate: string | null;
  gst: number | null;
  total: number | null;
  errorCount: number;
  warningCount: number;
}

export interface UploadResult {
  filename: string;
  outcome: "QUEUED" | "ALREADY_UPLOADED";
  period: string;
}

export interface Issue {
  id: number;
  ruleCode: string;
  severity: "ERROR" | "WARNING";
  field: string;
  expected: string | null;
  actual: string | null;
  canBeConfirmed: boolean;
}

export interface Correction {
  field: string;
  aiValue: string | null;
  correctedValue: string | null;
}

export type Values = Record<string, string | number | null>;

export interface InvoiceView {
  invoice: Values & { id: number; documentId: number; status: Status; version: number };
  lines: (Values & { lineNumber: number })[];
  issues: Issue[];
  corrections: Correction[];
  run: { modelName: string; promptVersion: string; durationMs: number };
}

export interface InvoiceEdit {
  version: number;
  invoice: Record<string, string | null>;
  lines: Record<string, string | number | null>[];
  checkedIssues: number[];
}

export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
  ) {
    super(message);
  }
}

async function fetchOk(path: string, options?: RequestInit): Promise<Response> {
  let response: Response;
  try {
    response = await fetch("/api/clients" + path, options);
  } catch {
    throw new ApiError("The app is not responding. Check that its window is still open.", 0);
  }
  if (!response.ok) {
    const body = await response.json().catch(() => null);
    throw new ApiError(body?.detail ?? body?.message ?? body?.error ?? "The request failed.", response.status);
  }
  return response;
}

async function request<T>(path: string, options?: RequestInit): Promise<T> {
  const response = await fetchOk(path, options);
  return (response.status === 204 ? undefined : await response.json()) as T;
}

/** Hands a file from the app to the browser's downloads. Returns its name. */
async function download(path: string): Promise<string> {
  const response = await fetchOk(path, { method: "POST" });
  const encodedName = /filename\*=UTF-8''([^;]+)/.exec(response.headers.get("Content-Disposition") ?? "")?.[1];
  const name = encodedName ? decodeURIComponent(encodedName) : "Purchase register.xlsx";
  const url = URL.createObjectURL(await response.blob());
  const link = document.createElement("a");
  link.href = url;
  link.download = name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
  return name;
}

function send<T>(method: string, path: string, data: unknown): Promise<T> {
  return request(path, {
    method,
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(data),
  });
}

const month = (client: number, period: number) => `/${client}/periods/${period}`;
const invoice = (client: number, id: number) => `/${client}/invoices/${id}`;

export const api = {
  clients: () => request<Client[]>(""),
  addClient: (name: string, gstin: string) => send<Client>("POST", "", { name, gstin }),
  periods: (client: number) => request<Period[]>(`/${client}/periods`),
  openPeriod: (client: number, period: string) => send<Period>("POST", `/${client}/periods`, { period }),
  documents: (client: number, period: number) => request<DocumentItem[]>(month(client, period) + "/documents"),
  upload: (client: number, period: number, files: FileList) => {
    const form = new FormData();
    for (const file of files) {
      form.append("files", file);
    }
    return request<UploadResult[]>(month(client, period) + "/documents", { method: "POST", body: form });
  },
  reprocess: (client: number, document: number) =>
    request<DocumentItem>(`/${client}/documents/${document}/reprocess`, { method: "POST" }),
  leaveOut: (client: number, document: number) =>
    request<void>(`/${client}/documents/${document}/leave-out`, { method: "POST" }),
  putBack: (client: number, document: number) =>
    request<void>(`/${client}/documents/${document}/put-back`, { method: "POST" }),
  exportMonth: (client: number, period: number) => download(month(client, period) + "/export.xlsx"),
  pdfText: (client: number, document: number) =>
    request<{ text: string }>(`/${client}/documents/${document}/scan`),
  fileUrl: (client: number, document: number) => `/api/clients/${client}/documents/${document}/file`,
  invoice: (client: number, id: number) => request<InvoiceView>(invoice(client, id)),
  correct: (client: number, id: number, edit: InvoiceEdit) =>
    send<InvoiceView>("PATCH", invoice(client, id), edit),
  approve: (client: number, id: number, version: number) =>
    send<InvoiceView>("POST", invoice(client, id) + "/approve", { version }),
  reopen: (client: number, id: number, version: number) =>
    send<InvoiceView>("POST", invoice(client, id) + "/reopen", { version }),
};
