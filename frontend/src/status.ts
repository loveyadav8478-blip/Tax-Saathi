import type { DocumentItem, Status } from "./api";

export const STATUS_NAMES: Record<Status, string> = {
  UPLOADED: "Waiting",
  QUEUED: "Waiting",
  EXTRACTING: "Reading now",
  CLEAN: "Clean",
  NEEDS_REVIEW: "Needs review",
  UNSUPPORTED: "Cannot be read",
  LEFT_OUT: "Left out",
  APPROVED: "Approved",
  EXPORTED: "Exported",
};

/** What the person has to do about an invoice. The month's bar, its filters and the list all use these. */
export interface Group {
  name: string;
  tone: "done" | "ready" | "problem" | "waiting" | "unreadable" | "aside";
  statuses: Status[];
}

export const GROUPS: Group[] = [
  { name: "Approved", tone: "done", statuses: ["APPROVED", "EXPORTED"] },
  { name: "Clean", tone: "ready", statuses: ["CLEAN"] },
  { name: "Needs review", tone: "problem", statuses: ["NEEDS_REVIEW"] },
  { name: "Waiting", tone: "waiting", statuses: ["UPLOADED", "QUEUED", "EXTRACTING"] },
  { name: "Cannot be read", tone: "unreadable", statuses: ["UNSUPPORTED"] },
  { name: "Left out", tone: "aside", statuses: ["LEFT_OUT"] },
];

export function toneOf(status: Status): Group["tone"] {
  return GROUPS.find((group) => group.statuses.includes(status))!.tone;
}

export function isApproved(item: DocumentItem): boolean {
  return item.status === "APPROVED" || item.status === "EXPORTED";
}
