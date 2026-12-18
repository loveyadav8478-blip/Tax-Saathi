package com.localinvoice.clients;

import java.time.YearMonth;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/clients")
public class ClientController {

    public record NewClient(String name, String gstin) {
    }

    public record NewPeriod(YearMonth period) {
    }

    private final ClientService clients;

    public ClientController(ClientService clients) {
        this.clients = clients;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Client create(@RequestBody NewClient request) {
        return clients.createClient(request.name(), request.gstin());
    }

    @GetMapping
    public List<Client> list() {
        return clients.listClients();
    }

    @PostMapping("/{clientId}/periods")
    @ResponseStatus(HttpStatus.CREATED)
    public FilingPeriod openPeriod(@PathVariable long clientId, @RequestBody NewPeriod request) {
        return clients.openPeriod(clientId, request.period());
    }

    @GetMapping("/{clientId}/periods")
    public List<FilingPeriod> listPeriods(@PathVariable long clientId) {
        return clients.listPeriods(clientId);
    }
}
