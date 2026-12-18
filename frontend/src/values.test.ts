import { describe as group, expect, test } from "vitest";
import type { DocumentItem, InvoiceView, Status } from "./api";
import {
  cleanNumber, hasTypingProblem, inOrder, inputFor, labelOf, longDate, nextToReview, parseDate, sumOfParts, toEdit, toForm,
  matches, rupees, shortDate, sumInPaise,
} from "./values";

const view: InvoiceView = {
  invoice: {
    id: 1, documentId: 2, status: "NEEDS_REVIEW", version: 4, supplierName: "Sample", supplierGstin: null,
    buyerGstin: null, invoiceNumber: "A/1", invoiceDate: "2026-12-01", placeOfSupply: "32", taxableValue: 100.1,
    cgst: 9, sgst: 9.01, igst: 0, cess: 0, roundOff: -0.11, total: 118,
  },
  lines: [{
    lineNumber: 3, description: "Chair", hsnSac: "9401", quantity: 2, rate: 50.05, taxableValue: 100.1,
    gstRate: 18, cgst: null, sgst: null, igst: null,
  }],
  issues: [],
  corrections: [],
  run: { modelName: "m", promptVersion: "v", durationMs: 1 },
};

group("numbers", () => {
  test.each([
    ["₹1,23,456.50", "123456.50"], ["Rs. 5", "5"], ["-0.40", "-0.40"], [" 12 ", "12"], [".5", ".5"],
    ["abc", null], ["1.2.3", null], ["", null], ["1e5", null],
  ])("reads %s as %s", (text, expected) => expect(cleanNumber(text)).toBe(expected));

  test("adds in whole paise", () => {
    expect(sumOfParts({ taxableValue: "0.10", cgst: "0.20", roundOff: "-0.30" })).toBe(0);
  });
});

group("dates", () => {
  test.each([
    ["05/11/2026", "2026-11-05"], ["5-11-2026", "2026-11-05"], ["31/12/2026", "2026-12-31"], ["31/02/2026", null],
    ["12/31/2026", null], ["2026-11-05", null], ["", null],
  ])("reads %s as %s", (text, expected) => expect(parseDate(text)).toBe(expected));

  test("spells the month", () => expect(longDate("05/11/2026")).toBe("5 November 2026"));
});

group("the form", () => {
  test("sends back what it received", () => {
    const edit = toEdit(toForm(view), 4, [7]);
    expect(edit.version).toBe(4);
    expect(edit.checkedIssues).toEqual([7]);
    expect(edit.invoice).toMatchObject({ supplierGstin: null, invoiceDate: "2026-12-01", taxableValue: "100.10", roundOff: "-0.11" });
    expect(edit.lines).toEqual([{
      lineNumber: 3, description: "Chair", hsnSac: "9401", quantity: "2", rate: "50.05", taxableValue: "100.10",
      gstRate: "18", cgst: null, sgst: null, igst: null,
    }]);
  });

  test("notices a wrong number before it is sent", () => {
    const form = toForm(view);
    expect(hasTypingProblem(form)).toBe(false);
    form.lines[0]!.values.rate = "5O.05";
    expect(hasTypingProblem(form)).toBe(true);
  });
});

test("names and finds the field of an issue", () => {
  expect(labelOf("lines[3].hsnSac")).toBe("Item 3, HSN");
  expect(inputFor("lines[3].tax")).toBe("lines[3].gstRate");
  expect(inputFor("page 2")).toBeNull();
});

test("goes to the worst invoice next and skips finished ones", () => {
  const item = (id: number, status: Status, errorCount = 0) => ({ id, status, errorCount }) as DocumentItem;
  const items = [item(1, "CLEAN"), item(2, "NEEDS_REVIEW", 1), item(3, "APPROVED"), item(4, "NEEDS_REVIEW", 5)];
  expect(nextToReview(items, 4)?.id).toBe(2);
  expect(nextToReview(items, 2)?.id).toBe(1);
  expect(nextToReview(items, 1)?.id).toBe(4);
  expect(nextToReview([item(3, "APPROVED")], 3)).toBeNull();
});

group("the list", () => {
  const item = (id: number, values: Partial<DocumentItem>) => ({
    id, status: "CLEAN", errorCount: 0, filename: `file-${id}.pdf`, supplierName: null, invoiceNumber: null,
    invoiceDate: null, gst: null, total: null, ...values,
  }) as DocumentItem;
  const items = [
    item(1, { supplierName: "Beta", invoiceNumber: "A-10", total: 5 }),
    item(2, { supplierName: "alpha", invoiceNumber: "A-9", total: 70 }),
    item(3, { status: "NEEDS_REVIEW", errorCount: 1 }),
  ];
  const ids = (...order: Parameters<typeof inOrder>) => inOrder(...order).map((found) => found.id);

  test("starts with the work", () => expect(ids(items, null, false)).toEqual([3, 1, 2]));
  test("sorts numbers inside text", () => expect(ids(items, "number", false)).toEqual([2, 1, 3]));
  test("keeps unknown amounts last both ways", () => {
    expect(ids(items, "total", true)).toEqual([2, 1, 3]);
    expect(ids(items, "total", false)).toEqual([1, 2, 3]);
  });
  test("finds every word in any order", () => {
    expect(matches(items[0]!, "a-10 beta")).toBe(true);
    expect(matches(items[0]!, "beta gamma")).toBe(false);
    expect(matches(items[2]!, "FILE-3")).toBe(true);
    expect(matches(items[2]!, "")).toBe(true);
  });
  test("adds exactly and writes the Indian way", () => {
    expect(rupees(sumInPaise([0.1, 0.2, null, 127738.7]))).toBe("1,27,739.00");
  });
  test("spells the month", () => expect(shortDate("2026-11-05")).toBe("5 Nov 2026"));
});
