package com.localinvoice.review;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Approving is an action of its own and not a status that a PATCH can set, because it has rules. */
@RestController
@RequestMapping("/api/clients/{clientId}")
public class InvoiceController {

    public record Version(Integer version) {
    }

    private final ReviewService review;

    public InvoiceController(ReviewService review) {
        this.review = review;
    }

    @GetMapping("/invoices/{invoiceId}")
    public InvoiceView invoice(@PathVariable long clientId, @PathVariable long invoiceId) {
        return review.view(clientId, invoiceId);
    }

    @PatchMapping("/invoices/{invoiceId}")
    public InvoiceView correct(@PathVariable long clientId, @PathVariable long invoiceId,
            @RequestBody InvoiceEdit edit) {
        review.correct(clientId, invoiceId, edit);
        return review.view(clientId, invoiceId);
    }

    @PostMapping("/invoices/{invoiceId}/approve")
    public InvoiceView approve(@PathVariable long clientId, @PathVariable long invoiceId,
            @RequestBody Version request) {
        review.approve(clientId, invoiceId, request.version());
        return review.view(clientId, invoiceId);
    }

    @PostMapping("/documents/{documentId}/leave-out")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leaveOut(@PathVariable long clientId, @PathVariable long documentId) {
        review.leaveOut(clientId, documentId);
    }

    @PostMapping("/documents/{documentId}/put-back")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void putBack(@PathVariable long clientId, @PathVariable long documentId) {
        review.putBack(clientId, documentId);
    }

    @PostMapping("/invoices/{invoiceId}/reopen")
    public InvoiceView reopen(@PathVariable long clientId, @PathVariable long invoiceId,
            @RequestBody Version request) {
        review.reopen(clientId, invoiceId, request.version());
        return review.view(clientId, invoiceId);
    }
}
