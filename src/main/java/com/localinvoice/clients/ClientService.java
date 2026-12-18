package com.localinvoice.clients;

import com.localinvoice.validation.Gstin;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ClientService {

    private static final int MAX_NAME_LENGTH = 200;

    private final JdbcClient jdbc;

    public ClientService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Client createClient(String name, String gstin) {
        if (name == null || name.isBlank() || name.strip().length() > MAX_NAME_LENGTH) {
            throw badRequest("The name is required and can have at most " + MAX_NAME_LENGTH + " characters.");
        }
        String normalisedGstin = gstin == null ? "" : gstin.strip().toUpperCase(Locale.ENGLISH);
        if (!Gstin.isValid(normalisedGstin)) {
            throw badRequest("The GSTIN is not valid. Check it for a mistyped character.");
        }
        try {
            return jdbc.sql("""
                    INSERT INTO client (name, gstin, state_code) VALUES (?, ?, ?)
                    RETURNING id, name, gstin, state_code
                    """)
                    .params(name.strip(), normalisedGstin, Gstin.stateCode(normalisedGstin))
                    .query(Client.class).single();
        } catch (DuplicateKeyException e) {
            throw conflict("A client with this GSTIN already exists.");
        }
    }

    public List<Client> listClients() {
        return jdbc.sql("SELECT id, name, gstin, state_code FROM client ORDER BY name, id")
                .query(Client.class).list();
    }

    public FilingPeriod openPeriod(long clientId, YearMonth month) {
        requireClient(clientId);
        if (month == null) {
            throw badRequest("The period is required, such as 2026-12.");
        }
        try {
            return jdbc.sql("""
                    INSERT INTO filing_period (client_id, period) VALUES (?, ?)
                    RETURNING id, period, status
                    """)
                    .params(clientId, month.toString())
                    .query(FilingPeriod.class).single();
        } catch (DuplicateKeyException e) {
            throw conflict("This client already has the period " + month + ".");
        }
    }

    public List<FilingPeriod> listPeriods(long clientId) {
        requireClient(clientId);
        return jdbc.sql("SELECT id, period, status FROM filing_period WHERE client_id = ? ORDER BY period DESC")
                .params(clientId).query(FilingPeriod.class).list();
    }

    /** Fails with 404 when the period belongs to another client. */
    public FilingPeriod requirePeriod(long clientId, long periodId) {
        return jdbc.sql("SELECT id, period, status FROM filing_period WHERE client_id = ? AND id = ?")
                .params(clientId, periodId).query(FilingPeriod.class).optional()
                .orElseThrow(() -> notFound("This client has no such period."));
    }

    public Client requireClient(long clientId) {
        return jdbc.sql("SELECT id, name, gstin, state_code FROM client WHERE id = ?")
                .params(clientId).query(Client.class).optional()
                .orElseThrow(() -> notFound("There is no such client."));
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }
}
