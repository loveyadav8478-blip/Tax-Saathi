package com.localinvoice.extraction;

import com.localinvoice.validation.InvoiceValues;
import com.localinvoice.validation.Issue;
import java.util.List;

/** Values read from a document, with every problem found while reading it. */
record ExtractedInvoice(InvoiceValues values, List<Issue> issues) {
}
