-- The buyer must be the client, so the rule needs the value that was printed.
ALTER TABLE invoice ADD COLUMN buyer_gstin VARCHAR(15);
