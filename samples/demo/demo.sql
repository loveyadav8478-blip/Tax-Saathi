--
-- PostgreSQL database dump
--

\restrict x6bqCEun0QHFQMG7vxN17MDcglrDdKYrmuVsrjinQR06l5bVMo8zYs9X20FeI40

-- Dumped from database version 17.12
-- Dumped by pg_dump version 17.12

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET transaction_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Name: reject_extraction_run_update(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.reject_extraction_run_update() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    RAISE EXCEPTION 'extraction_run rows are immutable';
END;
$$;


SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: client; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.client (
    id bigint NOT NULL,
    name character varying(200) NOT NULL,
    gstin character varying(15) NOT NULL,
    state_code character varying(2) NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT client_check CHECK (((state_code)::text = "left"((gstin)::text, 2))),
    CONSTRAINT client_gstin_check CHECK ((length((gstin)::text) = 15))
);


--
-- Name: client_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.client ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.client_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: document; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.document (
    id bigint NOT NULL,
    client_id bigint NOT NULL,
    filing_period_id bigint NOT NULL,
    filename character varying(255) NOT NULL,
    storage_path character varying(500) NOT NULL,
    sha256 character varying(64) NOT NULL,
    page_count integer,
    status character varying(20) DEFAULT 'UPLOADED'::character varying NOT NULL,
    unsupported_reason character varying(500),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT document_check CHECK ((((status)::text <> 'UNSUPPORTED'::text) OR (unsupported_reason IS NOT NULL))),
    CONSTRAINT document_page_count_check CHECK ((page_count > 0)),
    CONSTRAINT document_sha256_check CHECK (((sha256)::text ~ '^[0-9a-f]{64}$'::text)),
    CONSTRAINT document_status_check CHECK (((status)::text = ANY ((ARRAY['UPLOADED'::character varying, 'QUEUED'::character varying, 'EXTRACTING'::character varying, 'CLEAN'::character varying, 'NEEDS_REVIEW'::character varying, 'UNSUPPORTED'::character varying, 'LEFT_OUT'::character varying, 'APPROVED'::character varying, 'EXPORTED'::character varying])::text[])))
);


--
-- Name: document_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.document ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.document_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: extraction_run; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.extraction_run (
    id bigint NOT NULL,
    client_id bigint NOT NULL,
    document_id bigint NOT NULL,
    model_name character varying(100) NOT NULL,
    prompt_version character varying(50) NOT NULL,
    raw_output jsonb NOT NULL,
    duration_ms bigint NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT extraction_run_duration_ms_check CHECK ((duration_ms >= 0))
);


--
-- Name: extraction_run_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.extraction_run ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.extraction_run_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: field_correction; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.field_correction (
    id bigint NOT NULL,
    client_id bigint NOT NULL,
    invoice_id bigint NOT NULL,
    field_path character varying(100) NOT NULL,
    ai_value text,
    corrected_value text,
    corrected_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: field_correction_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.field_correction ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.field_correction_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: filing_period; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.filing_period (
    id bigint NOT NULL,
    client_id bigint NOT NULL,
    period character varying(7) NOT NULL,
    status character varying(10) DEFAULT 'OPEN'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT filing_period_period_check CHECK (((period)::text ~ '^[0-9]{4}-(0[1-9]|1[0-2])$'::text)),
    CONSTRAINT filing_period_status_check CHECK (((status)::text = ANY ((ARRAY['OPEN'::character varying, 'LOCKED'::character varying])::text[])))
);


--
-- Name: filing_period_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.filing_period ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.filing_period_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: flyway_schema_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.flyway_schema_history (
    installed_rank integer NOT NULL,
    version character varying(50),
    description character varying(200) NOT NULL,
    type character varying(20) NOT NULL,
    script character varying(1000) NOT NULL,
    checksum integer,
    installed_by character varying(100) NOT NULL,
    installed_on timestamp without time zone DEFAULT now() NOT NULL,
    execution_time integer NOT NULL,
    success boolean NOT NULL
);


--
-- Name: invoice; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.invoice (
    id bigint NOT NULL,
    client_id bigint NOT NULL,
    document_id bigint NOT NULL,
    supplier_gstin character varying(15),
    supplier_name character varying(200),
    invoice_number character varying(50),
    invoice_date date,
    place_of_supply character varying(2),
    taxable_value numeric(14,2),
    cgst numeric(14,2),
    sgst numeric(14,2),
    igst numeric(14,2),
    cess numeric(14,2),
    round_off numeric(14,2),
    total numeric(14,2),
    financial_year character varying(7),
    status character varying(20) NOT NULL,
    version integer DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    buyer_gstin character varying(15),
    CONSTRAINT invoice_check CHECK ((((status)::text <> ALL ((ARRAY['APPROVED'::character varying, 'EXPORTED'::character varying])::text[])) OR ((supplier_gstin IS NOT NULL) AND (invoice_number IS NOT NULL) AND (financial_year IS NOT NULL)))),
    CONSTRAINT invoice_financial_year_check CHECK (((financial_year)::text ~ '^[0-9]{4}-[0-9]{2}$'::text)),
    CONSTRAINT invoice_status_check CHECK (((status)::text = ANY ((ARRAY['CLEAN'::character varying, 'NEEDS_REVIEW'::character varying, 'LEFT_OUT'::character varying, 'APPROVED'::character varying, 'EXPORTED'::character varying])::text[])))
);


--
-- Name: invoice_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.invoice ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.invoice_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: invoice_line; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.invoice_line (
    id bigint NOT NULL,
    client_id bigint NOT NULL,
    invoice_id bigint NOT NULL,
    line_number integer NOT NULL,
    description character varying(500),
    hsn_sac character varying(8),
    quantity numeric(14,3),
    rate numeric(14,4),
    taxable_value numeric(14,2),
    gst_rate numeric(5,2),
    cgst numeric(14,2),
    sgst numeric(14,2),
    igst numeric(14,2),
    cess numeric(14,2),
    CONSTRAINT invoice_line_line_number_check CHECK ((line_number > 0))
);


--
-- Name: invoice_line_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.invoice_line ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.invoice_line_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: job; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.job (
    id bigint NOT NULL,
    client_id bigint NOT NULL,
    document_id bigint NOT NULL,
    status character varying(10) DEFAULT 'PENDING'::character varying NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    locked_at timestamp with time zone,
    run_after timestamp with time zone DEFAULT now() NOT NULL,
    last_error text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT job_attempts_check CHECK ((attempts >= 0)),
    CONSTRAINT job_status_check CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'RUNNING'::character varying, 'DONE'::character varying, 'FAILED'::character varying])::text[])))
);


--
-- Name: job_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.job ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.job_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: validation_issue; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.validation_issue (
    id bigint NOT NULL,
    client_id bigint NOT NULL,
    invoice_id bigint NOT NULL,
    rule_code character varying(50) NOT NULL,
    severity character varying(10) NOT NULL,
    field character varying(100),
    expected character varying(500),
    actual character varying(500),
    resolved boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT validation_issue_severity_check CHECK (((severity)::text = ANY ((ARRAY['ERROR'::character varying, 'WARNING'::character varying])::text[])))
);


--
-- Name: validation_issue_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.validation_issue ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.validation_issue_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Data for Name: client; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.client (id, name, gstin, state_code, created_at) FROM stdin;
1	Malabar Home Needs	32AAAAA0000A1ZB	32	2026-12-18 11:33:31.530012+00
2	Periyar Book House	32MMMMM0000M1Z8	32	2026-12-18 11:33:31.551553+00
3	Silverline Opticals	32NNNNN0000N1ZZ	32	2026-12-18 11:33:31.558825+00
4	Coastal Fresh Foods	32PPPPP0000P1ZH	32	2026-12-18 11:33:31.56708+00
5	Meridian Print Works	29QQQQQ0000Q1ZV	29	2026-12-18 11:33:31.57319+00
6	Nila Furniture Mart	32RRRRR0000R1ZZ	32	2026-12-18 11:33:31.57782+00
\.


--
-- Data for Name: document; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.document (id, client_id, filing_period_id, filename, storage_path, sha256, page_count, status, unsupported_reason, created_at) FROM stdin;
1	1	1	backwater-BWE-26-27-427.pdf	44/447a842cdbc0f95b6c1694627ae2e15074015fc9f45e21f57cab84f29587ffea	447a842cdbc0f95b6c1694627ae2e15074015fc9f45e21f57cab84f29587ffea	1	EXPORTED	\N	2026-12-18 11:33:31.794769+00
2	1	1	deccan-DOS-2026-434.pdf	ac/ac5f5a98e7f01f2dc40b5bf6c7acb85699cca5ac67587a177dc3f27ad1c4f38b	ac5f5a98e7f01f2dc40b5bf6c7acb85699cca5ac67587a177dc3f27ad1c4f38b	1	EXPORTED	\N	2026-12-18 11:33:31.818393+00
3	1	1	blue-BL-450.pdf	63/6345cea840dfd83146b8587c1aed0f5e6aacbd1c189c052f42684db5273a2c3f	6345cea840dfd83146b8587c1aed0f5e6aacbd1c189c052f42684db5273a2c3f	1	EXPORTED	\N	2026-12-18 11:33:31.841153+00
4	1	1	harbour-HL457.pdf	11/113b1834fe5f5d27288a0a8ad37a619e1ecee9a7d1bd725e73336783f5e63fe4	113b1834fe5f5d27288a0a8ad37a619e1ecee9a7d1bd725e73336783f5e63fe4	1	EXPORTED	\N	2026-12-18 11:33:31.855514+00
5	1	1	western-WGP-471.pdf	e7/e7ffafb0897f2fe64e5cd1c28a032d3dcd53c063c209f890ee04167a71736494	e7ffafb0897f2fe64e5cd1c28a032d3dcd53c063c209f890ee04167a71736494	1	EXPORTED	\N	2026-12-18 11:33:31.866604+00
6	1	1	konkan-KST-474-26.pdf	c8/c8b267808ffba7b8e1e637cd1d190cddbbbbd0bacb070f39860d6ce152341b04	c8b267808ffba7b8e1e637cd1d190cddbbbbd0bacb070f39860d6ce152341b04	1	EXPORTED	\N	2026-12-18 11:33:31.880567+00
7	1	1	green-GVP-487.pdf	2e/2ec7bb6b27cac68d46aa12064d71785c2caa188b3c2ead683d912b4555a3a375	2ec7bb6b27cac68d46aa12064d71785c2caa188b3c2ead683d912b4555a3a375	1	EXPORTED	\N	2026-12-18 11:33:31.893662+00
8	1	1	orbit-OTS26496.pdf	4e/4eb2e012522f1f79d7f850b4f070262a910ccaaea219f500512a7fdbc6e99360	4eb2e012522f1f79d7f850b4f070262a910ccaaea219f500512a7fdbc6e99360	1	EXPORTED	\N	2026-12-18 11:33:31.902502+00
12	1	2	deccan-DOS-2026-545.pdf	e7/e7984eeccc630d3d3f08f8cc9c6869d18da26f01c7dd1063fc2ef49d5983b6f8	e7984eeccc630d3d3f08f8cc9c6869d18da26f01c7dd1063fc2ef49d5983b6f8	1	NEEDS_REVIEW	\N	2026-12-18 11:33:35.541798+00
14	1	2	thrissur-TTH-560.pdf	7d/7d45ccb42b6c79881b1117062cc6dc8e3bdabd89501c929512d1d62eb1aef1a6	7d45ccb42b6c79881b1117062cc6dc8e3bdabd89501c929512d1d62eb1aef1a6	1	NEEDS_REVIEW	\N	2026-12-18 11:33:35.562547+00
17	1	2	orbit-OTS26583.pdf	20/20f2c5393578fe9252e9c563818938bfffe946daadaae2c93bfb93d6e324b865	20f2c5393578fe9252e9c563818938bfffe946daadaae2c93bfb93d6e324b865	1	NEEDS_REVIEW	\N	2026-12-18 11:33:35.591078+00
18	1	2	western-WGP-591.pdf	c2/c2ca781d392b7531e74674ed372bfdf0a20fecb9e9b32ea7c7897db86640d46f	c2ca781d392b7531e74674ed372bfdf0a20fecb9e9b32ea7c7897db86640d46f	1	CLEAN	\N	2026-12-18 11:33:35.600008+00
19	1	2	backwater-BWE-26-27-599.pdf	33/3335d96e97e1d744b0b439c3734067cc8d3c99c528317a6a96ddefda5f819304	3335d96e97e1d744b0b439c3734067cc8d3c99c528317a6a96ddefda5f819304	1	CLEAN	\N	2026-12-18 11:33:35.606857+00
20	1	2	blue-BL-529-copy.pdf	42/42230fe90d9afb4fafeaf02c5a5abc356e3fbd967337d6669d8621feb1399902	42230fe90d9afb4fafeaf02c5a5abc356e3fbd967337d6669d8621feb1399902	1	NEEDS_REVIEW	\N	2026-12-18 11:33:35.615466+00
21	1	2	nilgiri-NPM-610.pdf	f3/f379f19bc049db3a84dfc9b3faa5b828f6d82bd73afb136e01ad4d3552ed4148	f379f19bc049db3a84dfc9b3faa5b828f6d82bd73afb136e01ad4d3552ed4148	1	NEEDS_REVIEW	\N	2026-12-18 11:33:35.622348+00
22	1	2	konkan-KST-613-26.pdf	01/015c61b988cbb6af3a85e07b0f130caae520dbbd964dba793fbaf80d6f7a422c	015c61b988cbb6af3a85e07b0f130caae520dbbd964dba793fbaf80d6f7a422c	1	CLEAN	\N	2026-12-18 11:33:35.628733+00
23	1	2	western-WGP-628.pdf	3b/3bb8576a66431a1ea960774b42147ab574c48e90d76034d138f1d8f2439e2d52	3bb8576a66431a1ea960774b42147ab574c48e90d76034d138f1d8f2439e2d52	1	UNSUPPORTED	This is a scan or photo with no readable text.	2026-12-18 11:33:35.636227+00
24	1	2	thrissur-TTH-645.pdf	d9/d910e259389ff087fdc92df696b615dad668f38228040ecfefdfbbb2a1cdac7e	d910e259389ff087fdc92df696b615dad668f38228040ecfefdfbbb2a1cdac7e	1	UNSUPPORTED	This is a credit or debit note, not an invoice.	2026-12-18 11:33:35.643407+00
25	1	2	green-GVP-664.pdf	e6/e639430026f7f61e4de682680a78e797f0e5f210cdb32c60828259f7746b2d26	e639430026f7f61e4de682680a78e797f0e5f210cdb32c60828259f7746b2d26	1	CLEAN	\N	2026-12-18 11:33:35.650296+00
9	1	2	backwater-BWE-26-27-511.pdf	fb/fb6d11a0b2189a9e904ef081e85067d3d8e199aec6ee18eb90cb80ae7e5bb5e2	fb6d11a0b2189a9e904ef081e85067d3d8e199aec6ee18eb90cb80ae7e5bb5e2	1	APPROVED	\N	2026-12-18 11:33:35.508893+00
13	1	2	harbour-HL550.pdf	ac/ac34fc68e00f08f9ca2b5fc2dbe67e9f6f6f9ba5627ad70eec79777d2d6dd2e8	ac34fc68e00f08f9ca2b5fc2dbe67e9f6f6f9ba5627ad70eec79777d2d6dd2e8	1	APPROVED	\N	2026-12-18 11:33:35.549595+00
10	1	2	nilgiri-NPM-515.pdf	17/1722aec5703b8876990bcb79d5307d8ab778d6790619128c8f91e6f5b5ea52b9	1722aec5703b8876990bcb79d5307d8ab778d6790619128c8f91e6f5b5ea52b9	1	APPROVED	\N	2026-12-18 11:33:35.520448+00
11	1	2	blue-BL-529.pdf	d9/d926a148c74ba8fecdcb848306d95b092825672e701d5739b44ccc8e006fd51c	d926a148c74ba8fecdcb848306d95b092825672e701d5739b44ccc8e006fd51c	1	APPROVED	\N	2026-12-18 11:33:35.533453+00
15	1	2	green-GVP-576.pdf	b0/b0bc7a68629fc3a99d4c942f0fbd5ba1b94c481a1596b7a42012f07093084c35	b0bc7a68629fc3a99d4c942f0fbd5ba1b94c481a1596b7a42012f07093084c35	1	APPROVED	\N	2026-12-18 11:33:35.572914+00
16	1	2	konkan-KST-580-26.pdf	23/237727023941f96de7055437280163ac9526f062448fc0d4d87fb4b2bde59b54	237727023941f96de7055437280163ac9526f062448fc0d4d87fb4b2bde59b54	1	APPROVED	\N	2026-12-18 11:33:35.584204+00
28	2	3	orbit-OTS26699.pdf	65/650806eb260dec1153d2286338d39656b12142c0064a8a413682819723bef4dd	650806eb260dec1153d2286338d39656b12142c0064a8a413682819723bef4dd	1	CLEAN	\N	2026-12-18 11:33:37.482201+00
29	2	3	harbour-HL712.pdf	24/24f237a05488a410e2033148fe96509676fffabe6d3c436908cec7e5e1df7580	24f237a05488a410e2033148fe96509676fffabe6d3c436908cec7e5e1df7580	1	NEEDS_REVIEW	\N	2026-12-18 11:33:37.488905+00
30	2	3	blue-BL-722.pdf	ee/eebfd3283d2e124ea11d75515e39d10174669a53ac07cc69094612ec63477121	eebfd3283d2e124ea11d75515e39d10174669a53ac07cc69094612ec63477121	1	CLEAN	\N	2026-12-18 11:33:37.498195+00
27	2	3	western-WGP-686.pdf	26/26544d26704f20c08b396b196ab4ffad77699281d7fcfd7474534f0b758a035c	26544d26704f20c08b396b196ab4ffad77699281d7fcfd7474534f0b758a035c	1	APPROVED	\N	2026-12-18 11:33:37.474812+00
26	2	3	nilgiri-NPM-683.pdf	e8/e8772eea282b6fa104d008fbd21c25e9233545d4eaab29aaacdf16170e6f0a18	e8772eea282b6fa104d008fbd21c25e9233545d4eaab29aaacdf16170e6f0a18	1	APPROVED	\N	2026-12-18 11:33:37.465695+00
31	3	4	deccan-DOS-2026-725.pdf	51/51f88be4fc9ffb37c3c552090002986d020f2afba2d87d521ed473570dbd59da	51f88be4fc9ffb37c3c552090002986d020f2afba2d87d521ed473570dbd59da	1	CLEAN	\N	2026-12-18 11:33:38.580583+00
32	3	4	backwater-BWE-26-27-732.pdf	17/17207e8dec8a034efb0be99747b83c22ec5c72e2ec9785af81070c71bd350ea9	17207e8dec8a034efb0be99747b83c22ec5c72e2ec9785af81070c71bd350ea9	1	CLEAN	\N	2026-12-18 11:33:38.592048+00
33	3	4	orbit-OTS26740.pdf	4a/4a46791aefad735681a564bb1b923c132a8b69900c5a95c0b3f3b382b2440b96	4a46791aefad735681a564bb1b923c132a8b69900c5a95c0b3f3b382b2440b96	1	CLEAN	\N	2026-12-18 11:33:38.599432+00
34	3	4	blue-BL-755.pdf	12/1217a20cf1db39eaff0f003144c5a92b62c7a7ba779bfaedaa5dbeca0b82aded	1217a20cf1db39eaff0f003144c5a92b62c7a7ba779bfaedaa5dbeca0b82aded	1	CLEAN	\N	2026-12-18 11:33:38.60847+00
37	4	5	nilgiri-NPM-793.pdf	77/77aa7d216ee5fe986a5bf2ff49087fa2a8b6202424d097f6268139802665fe48	77aa7d216ee5fe986a5bf2ff49087fa2a8b6202424d097f6268139802665fe48	1	CLEAN	\N	2026-12-18 11:33:39.953233+00
38	4	5	blue-BL-797.pdf	10/103792ac5df82fb47913a2209ffe79dd2fd3347718870c933fdf479afff01547	103792ac5df82fb47913a2209ffe79dd2fd3347718870c933fdf479afff01547	1	NEEDS_REVIEW	\N	2026-12-18 11:33:39.960486+00
36	4	5	harbour-HL775.pdf	96/96d9c0076009fc39d92a47b458236337acd02c43c5dc97821314cdd6171a43d1	96d9c0076009fc39d92a47b458236337acd02c43c5dc97821314cdd6171a43d1	1	APPROVED	\N	2026-12-18 11:33:39.945277+00
39	4	5	harbour-HL805.pdf	3d/3d01257873ed231a2504a413613d34b9bc779c9a10fdbad58e371e8a453be03e	3d01257873ed231a2504a413613d34b9bc779c9a10fdbad58e371e8a453be03e	1	CLEAN	\N	2026-12-18 11:33:39.967011+00
35	4	5	harbour-HL758.pdf	32/320688a81ec39146c31e2d3eaff1f21db722285cdc58b748a75dd7e252319671	320688a81ec39146c31e2d3eaff1f21db722285cdc58b748a75dd7e252319671	1	APPROVED	\N	2026-12-18 11:33:39.937685+00
42	5	6	konkan-KST-848-26.pdf	f6/f6fc312c1c32fc643d16183dd76d0e713647ba98c3047e51156630952a156074	f6fc312c1c32fc643d16183dd76d0e713647ba98c3047e51156630952a156074	1	CLEAN	\N	2026-12-18 11:33:41.031302+00
46	6	7	western-WGP-873.pdf	3a/3ad780a1973a715089771d8a18acb50bcff1efd373845ba2742ece6eebda982d	3ad780a1973a715089771d8a18acb50bcff1efd373845ba2742ece6eebda982d	1	CLEAN	\N	2026-12-18 11:33:42.442706+00
40	5	6	nilgiri-NPM-824.pdf	b6/b60dbab038a77ccfbddbf0c2b6932fbf09461d67b9bb25013acf359f7d0e8491	b60dbab038a77ccfbddbf0c2b6932fbf09461d67b9bb25013acf359f7d0e8491	1	APPROVED	\N	2026-12-18 11:33:41.010208+00
41	5	6	deccan-DOS-2026-843.pdf	0e/0eb8e45b3bf617d9af82183705ac0fe4f51d9fd0eb586750ddbd490739ea637a	0eb8e45b3bf617d9af82183705ac0fe4f51d9fd0eb586750ddbd490739ea637a	1	APPROVED	\N	2026-12-18 11:33:41.024627+00
43	6	7	konkan-KST-853-26.pdf	94/94b4faddf1d0eb42bbc2aa26d9e1057f25e3896065b61b163b858821b8aac23c	94b4faddf1d0eb42bbc2aa26d9e1057f25e3896065b61b163b858821b8aac23c	1	CLEAN	\N	2026-12-18 11:33:42.418247+00
44	6	7	thrissur-TTH-862.pdf	0b/0b7c10ee78416d462a549a64dbda1c77e26401d8f9816ca96e18b9c16712f530	0b7c10ee78416d462a549a64dbda1c77e26401d8f9816ca96e18b9c16712f530	1	CLEAN	\N	2026-12-18 11:33:42.425699+00
45	6	7	harbour-HL867.pdf	1d/1df85ad78dc3e1c2b5971e72e2f87f49312aec9f907d37b2d4e739ab23c33b6e	1df85ad78dc3e1c2b5971e72e2f87f49312aec9f907d37b2d4e739ab23c33b6e	1	CLEAN	\N	2026-12-18 11:33:42.433467+00
\.


--
-- Data for Name: extraction_run; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.extraction_run (id, client_id, document_id, model_name, prompt_version, raw_output, duration_ms, created_at) FROM stdin;
1	1	1	sample-answers	v2	[{"answer": {"cess": "", "cgst": "2,452.59", "igst": "", "sgst": "2,452.59", "total": "32,156.00", "roundOff": "-0.18", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "03/11/2026", "supplierName": "Backwater Electricals", "taxableValue": "27,251.00", "invoiceNumber": "BWE/26-27/427", "placeOfSupply": "Kerala (32)", "supplierGstin": "32BBBBB0000B1Z2"}, "question": "header"}, {"answer": {"lines": [{"hsn": "8414", "cgst": "2,151.00", "igst": "", "rate": "2,390.00", "sgst": "2,151.00", "gstRate": "18", "quantity": "10", "description": "Ceiling fan, 1200 mm", "taxableValue": "23,900.00"}, {"hsn": "8537", "cgst": "301.59", "igst": "", "rate": "1,675.50", "sgst": "301.59", "gstRate": "18", "quantity": "2", "description": "MCB distribution box, 8 way", "taxableValue": "3,351.00"}]}, "question": "page 1"}]	328	2026-12-18 11:33:33.322767+00
2	1	2	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "11,160.00", "sgst": "", "total": "73,160.00", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "05-Nov-2026", "supplierName": "Deccan Office Systems", "taxableValue": "62,000.00", "invoiceNumber": "DOS/2026/434", "placeOfSupply": "Kerala (32)", "supplierGstin": "29DDDDD0000D1Z7"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9401", "cgst": "", "igst": "6,165.00", "rate": "6,850.00", "sgst": "", "gstRate": "18", "quantity": "5", "description": "Office chair, mesh back", "taxableValue": "34,250.00"}, {"hsn": "9403", "cgst": "", "igst": "4,995.00", "rate": "9,250.00", "sgst": "", "gstRate": "18", "quantity": "3", "description": "Steel filing cabinet, 4 drawer", "taxableValue": "27,750.00"}]}, "question": "page 1"}]	62	2026-12-18 11:33:33.487802+00
3	1	3	sample-answers	v2	[{"answer": {"cess": "", "cgst": "355.77", "igst": "", "sgst": "355.77", "total": "4,664.54", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "08-Nov-2026", "supplierName": "Blue Lotus Cleaning Supplies", "taxableValue": "3,953.00", "invoiceNumber": "BL-450", "placeOfSupply": "Kerala (32)", "supplierGstin": "32FFFFF0000F1Z2"}, "question": "header"}, {"answer": {"lines": [{"hsn": "3402", "cgst": "209.25", "igst": "", "rate": "465.00", "sgst": "209.25", "gstRate": "18", "quantity": "5", "description": "Floor cleaner, 5 litre", "taxableValue": "2,325.00"}, {"hsn": "3923", "cgst": "146.52", "igst": "", "rate": "148.00", "sgst": "146.52", "gstRate": "18", "quantity": "11", "description": "Garbage bags, large, pack of 30", "taxableValue": "1,628.00"}]}, "question": "page 1"}]	56	2026-12-18 11:33:33.58377+00
4	1	4	sample-answers	v2	[{"answer": {"cess": "", "cgst": "432.90", "igst": "", "sgst": "432.90", "total": "5,675.80", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "11/11/2026", "supplierName": "Harbour Logistics", "taxableValue": "4,810.00", "invoiceNumber": "HL457", "placeOfSupply": "Kerala (32)", "supplierGstin": "32EEEEE0000E1ZB"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9967", "cgst": "432.90", "igst": "", "rate": "185.00", "sgst": "432.90", "gstRate": "18", "quantity": "26", "description": "Warehouse handling, per pallet", "taxableValue": "4,810.00"}]}, "question": "page 1"}]	103	2026-12-18 11:33:33.710892+00
5	1	5	sample-answers	v2	[{"answer": {"cess": "", "cgst": "97.20", "igst": "", "sgst": "97.20", "total": "1,274.40", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "14-Nov-2026", "supplierName": "Western Ghats Printers", "taxableValue": "1,080.00", "invoiceNumber": "WGP/471", "placeOfSupply": "Kerala (32)", "supplierGstin": "32GGGGG0000G1ZT"}, "question": "header"}, {"answer": {"lines": [{"hsn": "4821", "cgst": "97.20", "igst": "", "rate": "540.00", "sgst": "97.20", "gstRate": "18", "quantity": "2", "description": "Product labels, roll of 1,000", "taxableValue": "1,080.00"}]}, "question": "page 1"}]	19	2026-12-18 11:33:33.764028+00
6	1	6	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "4,662.90", "sgst": "", "total": "30,568.00", "roundOff": "0.10", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "19/11/2026", "supplierName": "Konkan Steel Traders", "taxableValue": "25,905.00", "invoiceNumber": "KST/474/26", "placeOfSupply": "Kerala (32)", "supplierGstin": "27JJJJJ0000J1ZQ"}, "question": "header"}, {"answer": {"lines": [{"hsn": "7306", "cgst": "", "igst": "2,419.20", "rate": "1,120.00", "sgst": "", "gstRate": "18", "quantity": "12", "description": "MS square tube, 25 mm, 6 m", "taxableValue": "13,440.00"}, {"hsn": "7308", "cgst": "", "igst": "1,134.00", "rate": "3,150.00", "sgst": "", "gstRate": "18", "quantity": "2", "description": "Slotted angle rack, 6 ft", "taxableValue": "6,300.00"}, {"hsn": "7326", "cgst": "", "igst": "1,109.70", "rate": "685.00", "sgst": "", "gstRate": "18", "quantity": "9", "description": "Steel shelf panel", "taxableValue": "6,165.00"}]}, "question": "page 1"}]	61	2026-12-18 11:33:33.844737+00
7	1	7	sample-answers	v2	[{"answer": {"cess": "", "cgst": "431.13", "igst": "", "sgst": "431.13", "total": "18,107.26", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "22-Nov-2026", "supplierName": "Green Valley Pantry", "taxableValue": "17,245.00", "invoiceNumber": "GVP/487", "placeOfSupply": "Kerala (32)", "supplierGstin": "32LLLLL0000L1ZH"}, "question": "header"}, {"answer": {"lines": [{"hsn": "1701", "cgst": "177.63", "igst": "", "rate": "245.00", "sgst": "177.63", "gstRate": "5", "quantity": "29", "description": "Cane sugar, 5 kg", "taxableValue": "7,105.00"}, {"hsn": "0901", "cgst": "253.50", "igst": "", "rate": "780.00", "sgst": "253.50", "gstRate": "5", "quantity": "13", "description": "Filter coffee powder, 1 kg", "taxableValue": "10,140.00"}]}, "question": "page 1"}]	52	2026-12-18 11:33:33.915568+00
8	1	8	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "630.00", "sgst": "", "total": "4,130.00", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "27/11/2026", "supplierName": "Orbit Telecom Services", "taxableValue": "3,500.00", "invoiceNumber": "OTS26496", "placeOfSupply": "Kerala (32)", "supplierGstin": "36HHHHH0000H1ZC"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9984", "cgst": "", "igst": "630.00", "rate": "250.00", "sgst": "", "gstRate": "18", "quantity": "14", "description": "Static IP address, one month", "taxableValue": "3,500.00"}]}, "question": "page 1"}]	55	2026-12-18 11:33:33.987497+00
27	2	29	sample-answers	v2	[{"answer": {"cess": "", "cgst": "3,579.75", "igst": "", "sgst": "3,579.75", "total": "46,934.50", "roundOff": "", "buyerGstin": "32MMMMM0000M1Z8", "invoiceDate": "13/12/2026", "supplierName": "Harbour Logistics", "taxableValue": "39,775.00", "invoiceNumber": "HL712", "placeOfSupply": "Kerala (32)", "supplierGstin": "32EEEEE0000E1ZB"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9967", "cgst": "249.75", "igst": "", "rate": "185.00", "sgst": "249.75", "gstRate": "18", "quantity": "150", "description": "Warehouse handling, per pallet", "taxableValue": "2,775.00"}, {"hsn": "9965", "cgst": "3,330.00", "igst": "", "rate": "7,400.00", "sgst": "3,330.00", "gstRate": "18", "quantity": "5", "description": "Goods transport, Kochi to Thrissur", "taxableValue": "37,000.00"}]}, "question": "page 1"}]	54	2026-12-18 11:33:38.264781+00
9	1	9	sample-answers	v2	[{"answer": {"cess": "", "cgst": "6,231.15", "igst": "", "sgst": "6,231.15", "total": "81,697.00", "roundOff": "-0.30", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "01/12/2026", "supplierName": "Backwater Electricals", "taxableValue": "69,235.00", "invoiceNumber": "BWE/26-27/511", "placeOfSupply": "Kerala (32)", "supplierGstin": "32BBBBB0000B1Z2"}, "question": "header"}, {"answer": {"lines": [{"hsn": "8544", "cgst": "770.40", "igst": "", "rate": "2,140.00", "sgst": "770.40", "gstRate": "18", "quantity": "4", "description": "Copper wire, 2.5 sq mm, 90 m", "taxableValue": "8,560.00"}, {"hsn": "9405", "cgst": "1,156.50", "igst": "", "rate": "1,285.00", "sgst": "1,156.50", "gstRate": "18", "quantity": "10", "description": "LED panel light, 40 W", "taxableValue": "12,850.00"}, {"hsn": "8537", "cgst": "1,507.95", "igst": "", "rate": "1,675.50", "sgst": "1,507.95", "gstRate": "18", "quantity": "10", "description": "MCB distribution box, 8 way", "taxableValue": "16,755.00"}, {"hsn": "8414", "cgst": "2,796.30", "igst": "", "rate": "2,390.00", "sgst": "2,796.30", "gstRate": "18", "quantity": "13", "description": "Ceiling fan, 1200 mm", "taxableValue": "31,070.00"}]}, "question": "page 1"}]	22	2026-12-18 11:33:36.046205+00
10	1	10	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "801.00", "sgst": "", "total": "5,251.00", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "02-Dec-2026", "supplierName": "Nilgiri Paper Mart", "taxableValue": "4,450.00", "invoiceNumber": "NPM-515", "placeOfSupply": "Kerala (32)", "supplierGstin": "33CCCCC0000C1ZR"}, "question": "header"}, {"answer": {"lines": [{"hsn": "3921", "cgst": "", "igst": "801.00", "rate": "890.00", "sgst": "", "gstRate": "18", "quantity": "5", "description": "Bubble wrap roll, 50 m", "taxableValue": "4,450.00"}]}, "question": "page 1"}]	48	2026-12-18 11:33:36.11618+00
11	1	11	sample-answers	v2	[{"answer": {"cess": "", "cgst": "106.56", "igst": "", "sgst": "106.56", "total": "1,397.12", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "03-Dec-2026", "supplierName": "Blue Lotus Cleaning Supplies", "taxableValue": "1,184.00", "invoiceNumber": "BL-529", "placeOfSupply": "Kerala (32)", "supplierGstin": "32FFFFF0000F1Z2"}, "question": "header"}, {"answer": {"lines": [{"hsn": "3923", "cgst": "106.56", "igst": "", "rate": "148.00", "sgst": "106.56", "gstRate": "18", "quantity": "8", "description": "Garbage bags, large, pack of 30", "taxableValue": "1,184.00"}]}, "question": "page 1"}]	49	2026-12-18 11:33:36.179527+00
12	1	12	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "26,037.00", "sgst": "", "total": "1,70,687.00", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "04-Dec-2026", "supplierName": "Deccan Office Systems", "taxableValue": "1,44,650.00", "invoiceNumber": "DOS/2026/545", "placeOfSupply": "Kerala (32)", "supplierGstin": "29DDDDD0000D1Z7"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9401", "cgst": "", "igst": "6,165.00", "rate": "6,850.00", "sgst": "", "gstRate": "18", "quantity": "50", "description": "Office chair, mesh back", "taxableValue": "34,250.00"}, {"hsn": "9403", "cgst": "", "igst": "19,872.00", "rate": "18,400.00", "sgst": "", "gstRate": "18", "quantity": "6", "description": "Height adjustable desk, 1.4 m", "taxableValue": "1,10,400.00"}]}, "question": "page 1"}]	23	2026-12-18 11:33:36.236446+00
13	1	13	sample-answers	v2	[{"answer": {"cess": "", "cgst": "133.20", "igst": "", "sgst": "133.20", "total": "1,746.40", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "05/12/2026", "supplierName": "Harbour Logistics", "taxableValue": "1,480.00", "invoiceNumber": "HL550", "placeOfSupply": "Kerala (32)", "supplierGstin": "32EEEEE0000E1ZB"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9967", "cgst": "133.20", "igst": "", "rate": "185.00", "sgst": "133.20", "gstRate": "18", "quantity": "8", "description": "Warehouse handling, per pallet", "taxableValue": "1,480.00"}]}, "question": "page 1"}]	50	2026-12-18 11:33:36.30747+00
14	1	14	sample-answers	v2	[{"answer": {"cess": "", "cgst": "3,483.00", "igst": "", "sgst": "3,483.00", "total": "45,666.00", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "07/12/2026", "supplierName": "Thrissur Tools and Hardware", "taxableValue": "38,700.00", "invoiceNumber": "TTH-560", "placeOfSupply": "Kerala (32)", "supplierGstin": "32KKKKK0000K1ZQ"}, "question": "header"}, {"answer": {"lines": [{"hsn": "8467", "cgst": "1,944.00", "igst": "", "rate": "5,400.00", "sgst": "1,944.00", "gstRate": "18", "quantity": "4", "description": "Cordless drill, 18 V", "taxableValue": "21,600.00"}, {"hsn": "7616", "cgst": "1,539.00", "igst": "", "rate": "4,275.00", "sgst": "1,539.00", "gstRate": "18", "quantity": "6", "description": "Aluminium ladder, 8 step", "taxableValue": "17,100.00"}]}, "question": "page 1"}]	56	2026-12-18 11:33:36.381939+00
15	1	15	sample-answers	v2	[{"answer": {"cess": "", "cgst": "401.00", "igst": "", "sgst": "401.00", "total": "16,842.00", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "07-Dec-2026", "supplierName": "Green Valley Pantry", "taxableValue": "16,040.00", "invoiceNumber": "GVP/576", "placeOfSupply": "Kerala (32)", "supplierGstin": "32LLLLL0000L1ZH"}, "question": "header"}, {"answer": {"lines": [{"hsn": "1701", "cgst": "245.00", "igst": "", "rate": "245.00", "sgst": "245.00", "gstRate": "5", "quantity": "40", "description": "Cane sugar, 5 kg", "taxableValue": "9,800.00"}, {"hsn": "0901", "cgst": "156.00", "igst": "", "rate": "780.00", "sgst": "156.00", "gstRate": "5", "quantity": "8", "description": "Filter coffee powder, 1 kg", "taxableValue": "6,240.00"}]}, "question": "page 1"}]	68	2026-12-18 11:33:36.4716+00
16	1	16	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "3,402.00", "sgst": "", "total": "22,302.00", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "08/12/2026", "supplierName": "Konkan Steel Traders", "taxableValue": "18,900.00", "invoiceNumber": "KST/580/26", "placeOfSupply": "Kerala (32)", "supplierGstin": "27JJJJJ0000J1ZQ"}, "question": "header"}, {"answer": {"lines": [{"hsn": "7308", "cgst": "", "igst": "3,402.00", "rate": "3,150.00", "sgst": "", "gstRate": "18", "quantity": "6", "description": "Slotted angle rack, 6 ft", "taxableValue": "18,900.00"}]}, "question": "page 1"}]	57	2026-12-18 11:33:36.542326+00
17	1	17	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "2,294.64", "sgst": "", "total": "15,042.64", "roundOff": "", "buyerGstin": "32MMMMM0000M1Z8", "invoiceDate": "09/12/2026", "supplierName": "Orbit Telecom Services", "taxableValue": "12,748.00", "invoiceNumber": "OTS26583", "placeOfSupply": "Kerala (32)", "supplierGstin": "36HHHHH0000H1ZC"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9984", "cgst": "", "igst": "539.64", "rate": "1,499.00", "sgst": "", "gstRate": "18", "quantity": "2", "description": "Broadband, 200 Mbps, one month", "taxableValue": "2,998.00"}, {"hsn": "9984", "cgst": "", "igst": "1,755.00", "rate": "250.00", "sgst": "", "gstRate": "18", "quantity": "39", "description": "Static IP address, one month", "taxableValue": "9,750.00"}]}, "question": "page 1"}]	58	2026-12-18 11:33:36.620227+00
18	1	18	sample-answers	v2	[{"answer": {"cess": "", "cgst": "4,491.90", "igst": "", "sgst": "4,491.90", "total": "58,893.80", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "10-Dec-2026", "supplierName": "Western Ghats Printers", "taxableValue": "49,910.00", "invoiceNumber": "WGP/591", "placeOfSupply": "Kerala (32)", "supplierGstin": "32GGGGG0000G1ZT"}, "question": "header"}, {"answer": {"lines": [{"hsn": "4820", "cgst": "262.80", "igst": "", "rate": "1,460.00", "sgst": "262.80", "gstRate": "18", "quantity": "2", "description": "Bill books, 100 leaves, set of 20", "taxableValue": "2,920.00"}, {"hsn": "4821", "cgst": "291.60", "igst": "", "rate": "540.00", "sgst": "291.60", "gstRate": "18", "quantity": "6", "description": "Product labels, roll of 1,000", "taxableValue": "3,240.00"}, {"hsn": "9405", "cgst": "3,937.50", "igst": "", "rate": "8,750.00", "sgst": "3,937.50", "gstRate": "18", "quantity": "5", "description": "Shop signboard, 8 x 3 ft", "taxableValue": "43,750.00"}]}, "question": "page 1"}]	52	2026-12-18 11:33:36.689001+00
19	1	19	sample-answers	v2	[{"answer": {"cess": "", "cgst": "603.18", "igst": "", "sgst": "603.18", "total": "7,908.00", "roundOff": "-0.36", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "11/12/2026", "supplierName": "Backwater Electricals", "taxableValue": "6,702.00", "invoiceNumber": "BWE/26-27/599", "placeOfSupply": "Kerala (32)", "supplierGstin": "32BBBBB0000B1Z2"}, "question": "header"}, {"answer": {"lines": [{"hsn": "8537", "cgst": "603.18", "igst": "", "rate": "1,675.50", "sgst": "603.18", "gstRate": "18", "quantity": "4", "description": "MCB distribution box, 8 way", "taxableValue": "6,702.00"}]}, "question": "page 1"}]	59	2026-12-18 11:33:36.76777+00
20	1	20	sample-answers	v2	[{"answer": {"cess": "", "cgst": "106.56", "igst": "", "sgst": "106.56", "total": "1,397.12", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "03-Dec-2026", "supplierName": "Blue Lotus Cleaning Supplies", "taxableValue": "1,184.00", "invoiceNumber": "BL-529", "placeOfSupply": "Kerala (32)", "supplierGstin": "32FFFFF0000F1Z2"}, "question": "header"}, {"answer": {"lines": [{"hsn": "3923", "cgst": "106.56", "igst": "", "rate": "148.00", "sgst": "106.56", "gstRate": "18", "quantity": "8", "description": "Garbage bags, large, pack of 30", "taxableValue": "1,184.00"}]}, "question": "page 1"}]	54	2026-12-18 11:33:36.840105+00
21	1	21	sample-answers	v2	[{"answer": {"cess": "", "cgst": "2,779.20", "igst": "", "sgst": "2,779.20", "total": "36,438.00", "roundOff": "-0.40", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "14-Dec-2026", "supplierName": "Nilgiri Paper Mart", "taxableValue": "30,880.00", "invoiceNumber": "NPM-610", "placeOfSupply": "Kerala (32)", "supplierGstin": "33CCCCC0000C1ZR"}, "question": "header"}, {"answer": {"lines": [{"hsn": "4802", "cgst": "2,138.40", "igst": "", "rate": "1,980.00", "sgst": "2,138.40", "gstRate": "18", "quantity": "12", "description": "A4 copier paper, 75 gsm, box of 10", "taxableValue": "23,760.00"}, {"hsn": "3921", "cgst": "640.80", "igst": "", "rate": "890.00", "sgst": "640.80", "gstRate": "18", "quantity": "8", "description": "Bubble wrap roll, 50 m", "taxableValue": "7,120.00"}]}, "question": "page 1"}]	53	2026-12-18 11:33:36.912208+00
22	1	22	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "3,898.80", "sgst": "", "total": "25,559.00", "roundOff": "0.20", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "15/12/2026", "supplierName": "Konkan Steel Traders", "taxableValue": "21,660.00", "invoiceNumber": "KST/613/26", "placeOfSupply": "Kerala (32)", "supplierGstin": "27JJJJJ0000J1ZQ"}, "question": "header"}, {"answer": {"lines": [{"hsn": "7306", "cgst": "", "igst": "2,419.20", "rate": "1,120.00", "sgst": "", "gstRate": "18", "quantity": "12", "description": "MS square tube, 25 mm, 6 m", "taxableValue": "13,440.00"}, {"hsn": "7326", "cgst": "", "igst": "1,479.60", "rate": "685.00", "sgst": "", "gstRate": "18", "quantity": "12", "description": "Steel shelf panel", "taxableValue": "8,220.00"}]}, "question": "page 1"}]	54	2026-12-18 11:33:36.980501+00
23	1	25	sample-answers	v2	[{"answer": {"cess": "", "cgst": "296.38", "igst": "", "sgst": "296.38", "total": "12,447.76", "roundOff": "", "buyerGstin": "32AAAAA0000A1ZB", "invoiceDate": "17-Dec-2026", "supplierName": "Green Valley Pantry", "taxableValue": "11,855.00", "invoiceNumber": "GVP/664", "placeOfSupply": "Kerala (32)", "supplierGstin": "32LLLLL0000L1ZH"}, "question": "header"}, {"answer": {"lines": [{"hsn": "0901", "cgst": "253.50", "igst": "", "rate": "780.00", "sgst": "253.50", "gstRate": "5", "quantity": "13", "description": "Filter coffee powder, 1 kg", "taxableValue": "10,140.00"}, {"hsn": "1701", "cgst": "42.88", "igst": "", "rate": "245.00", "sgst": "42.88", "gstRate": "5", "quantity": "7", "description": "Cane sugar, 5 kg", "taxableValue": "1,715.00"}]}, "question": "page 1"}]	12	2026-12-18 11:33:37.029886+00
24	2	26	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "8.50", "sgst": "", "total": "179.00", "roundOff": "0.50", "buyerGstin": "32MMMMM0000M1Z8", "invoiceDate": "02-Dec-2026", "supplierName": "Nilgiri Paper Mart", "taxableValue": "170.00", "invoiceNumber": "NPM-683", "placeOfSupply": "Kerala (32)", "supplierGstin": "33CCCCC0000C1ZR"}, "question": "header"}, {"answer": {"lines": [{"hsn": "4819", "cgst": "", "igst": "8.50", "rate": "42.50", "sgst": "", "gstRate": "5", "quantity": "4", "description": "Corrugated carton, 18 x 12 x 12", "taxableValue": "170.00"}]}, "question": "page 1"}]	11	2026-12-18 11:33:38.058927+00
25	2	27	sample-answers	v2	[{"answer": {"cess": "", "cgst": "2,362.50", "igst": "", "sgst": "2,362.50", "total": "30,975.00", "roundOff": "", "buyerGstin": "32MMMMM0000M1Z8", "invoiceDate": "06-Dec-2026", "supplierName": "Western Ghats Printers", "taxableValue": "26,250.00", "invoiceNumber": "WGP/686", "placeOfSupply": "Kerala (32)", "supplierGstin": "32GGGGG0000G1ZT"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9405", "cgst": "2,362.50", "igst": "", "rate": "8,750.00", "sgst": "2,362.50", "gstRate": "18", "quantity": "3", "description": "Shop signboard, 8 x 3 ft", "taxableValue": "26,250.00"}]}, "question": "page 1"}]	56	2026-12-18 11:33:38.126458+00
26	2	28	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "1,618.92", "sgst": "", "total": "10,612.92", "roundOff": "", "buyerGstin": "32MMMMM0000M1Z8", "invoiceDate": "09/12/2026", "supplierName": "Orbit Telecom Services", "taxableValue": "8,994.00", "invoiceNumber": "OTS26699", "placeOfSupply": "Kerala (32)", "supplierGstin": "36HHHHH0000H1ZC"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9984", "cgst": "", "igst": "1,618.92", "rate": "1,499.00", "sgst": "", "gstRate": "18", "quantity": "6", "description": "Broadband, 200 Mbps, one month", "taxableValue": "8,994.00"}]}, "question": "page 1"}]	55	2026-12-18 11:33:38.195072+00
28	2	30	sample-answers	v2	[{"answer": {"cess": "", "cgst": "125.55", "igst": "", "sgst": "125.55", "total": "1,646.10", "roundOff": "", "buyerGstin": "32MMMMM0000M1Z8", "invoiceDate": "15-Dec-2026", "supplierName": "Blue Lotus Cleaning Supplies", "taxableValue": "1,395.00", "invoiceNumber": "BL-722", "placeOfSupply": "Kerala (32)", "supplierGstin": "32FFFFF0000F1Z2"}, "question": "header"}, {"answer": {"lines": [{"hsn": "3402", "cgst": "125.55", "igst": "", "rate": "465.00", "sgst": "125.55", "gstRate": "18", "quantity": "3", "description": "Floor cleaner, 5 litre", "taxableValue": "1,395.00"}]}, "question": "page 1"}]	60	2026-12-18 11:33:38.338459+00
29	3	31	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "2,466.00", "sgst": "", "total": "16,166.00", "roundOff": "", "buyerGstin": "32NNNNN0000N1ZZ", "invoiceDate": "03-Dec-2026", "supplierName": "Deccan Office Systems", "taxableValue": "13,700.00", "invoiceNumber": "DOS/2026/725", "placeOfSupply": "Kerala (32)", "supplierGstin": "29DDDDD0000D1Z7"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9401", "cgst": "", "igst": "2,466.00", "rate": "6,850.00", "sgst": "", "gstRate": "18", "quantity": "2", "description": "Office chair, mesh back", "taxableValue": "13,700.00"}]}, "question": "page 1"}]	14	2026-12-18 11:33:39.373328+00
30	3	32	sample-answers	v2	[{"answer": {"cess": "", "cgst": "3,348.14", "igst": "", "sgst": "3,348.14", "total": "43,898.00", "roundOff": "0.22", "buyerGstin": "32NNNNN0000N1ZZ", "invoiceDate": "08/12/2026", "supplierName": "Backwater Electricals", "taxableValue": "37,201.50", "invoiceNumber": "BWE/26-27/732", "placeOfSupply": "Kerala (32)", "supplierGstin": "32BBBBB0000B1Z2"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9405", "cgst": "1,387.80", "igst": "", "rate": "1,285.00", "sgst": "1,387.80", "gstRate": "18", "quantity": "12", "description": "LED panel light, 40 W", "taxableValue": "15,420.00"}, {"hsn": "8537", "cgst": "1,960.34", "igst": "", "rate": "1,675.50", "sgst": "1,960.34", "gstRate": "18", "quantity": "13", "description": "MCB distribution box, 8 way", "taxableValue": "21,781.50"}]}, "question": "page 1"}]	55	2026-12-18 11:33:39.444282+00
31	3	33	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "539.64", "sgst": "", "total": "3,537.64", "roundOff": "", "buyerGstin": "32NNNNN0000N1ZZ", "invoiceDate": "09/12/2026", "supplierName": "Orbit Telecom Services", "taxableValue": "2,998.00", "invoiceNumber": "OTS26740", "placeOfSupply": "Kerala (32)", "supplierGstin": "36HHHHH0000H1ZC"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9984", "cgst": "", "igst": "539.64", "rate": "1,499.00", "sgst": "", "gstRate": "18", "quantity": "2", "description": "Broadband, 200 Mbps, one month", "taxableValue": "2,998.00"}]}, "question": "page 1"}]	51	2026-12-18 11:33:39.506116+00
32	3	34	sample-answers	v2	[{"answer": {"cess": "", "cgst": "780.74", "igst": "", "sgst": "780.74", "total": "13,717.48", "roundOff": "", "buyerGstin": "32NNNNN0000N1ZZ", "invoiceDate": "12-Dec-2026", "supplierName": "Blue Lotus Cleaning Supplies", "taxableValue": "12,156.00", "invoiceNumber": "BL-755", "placeOfSupply": "Kerala (32)", "supplierGstin": "32FFFFF0000F1Z2"}, "question": "header"}, {"answer": {"lines": [{"hsn": "3402", "cgst": "167.40", "igst": "", "rate": "465.00", "sgst": "167.40", "gstRate": "18", "quantity": "4", "description": "Floor cleaner, 5 litre", "taxableValue": "1,860.00"}, {"hsn": "9603", "cgst": "90.00", "igst": "", "rate": "720.00", "sgst": "90.00", "gstRate": "5", "quantity": "5", "description": "Microfibre mop set", "taxableValue": "3,600.00"}, {"hsn": "3401", "cgst": "30.50", "igst": "", "rate": "610.00", "sgst": "30.50", "gstRate": "5", "quantity": "2", "description": "Hand wash refill, 5 litre", "taxableValue": "1,220.00"}, {"hsn": "3923", "cgst": "492.84", "igst": "", "rate": "148.00", "sgst": "492.84", "gstRate": "18", "quantity": "37", "description": "Garbage bags, large, pack of 30", "taxableValue": "5,476.00"}]}, "question": "page 1"}]	58	2026-12-18 11:33:39.574303+00
33	4	35	sample-answers	v2	[{"answer": {"cess": "", "cgst": "4,229.10", "igst": "", "sgst": "4,229.10", "total": "55,448.20", "roundOff": "", "buyerGstin": "32PPPPP0000P1ZH", "invoiceDate": "01/12/2026", "supplierName": "Harbour Logistics", "taxableValue": "46,990.00", "invoiceNumber": "HL758", "placeOfSupply": "Kerala (32)", "supplierGstin": "32EEEEE0000E1ZB"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9967", "cgst": "233.10", "igst": "", "rate": "185.00", "sgst": "233.10", "gstRate": "18", "quantity": "14", "description": "Warehouse handling, per pallet", "taxableValue": "2,590.00"}, {"hsn": "9965", "cgst": "3,996.00", "igst": "", "rate": "7,400.00", "sgst": "3,996.00", "gstRate": "18", "quantity": "6", "description": "Goods transport, Kochi to Thrissur", "taxableValue": "44,400.00"}]}, "question": "page 1"}]	13	2026-12-18 11:33:40.602489+00
34	4	36	sample-answers	v2	[{"answer": {"cess": "", "cgst": "2,980.35", "igst": "", "sgst": "2,980.35", "total": "39,075.70", "roundOff": "", "buyerGstin": "32PPPPP0000P1ZH", "invoiceDate": "08/12/2026", "supplierName": "Harbour Logistics", "taxableValue": "33,115.00", "invoiceNumber": "HL775", "placeOfSupply": "Kerala (32)", "supplierGstin": "32EEEEE0000E1ZB"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9967", "cgst": "316.35", "igst": "", "rate": "185.00", "sgst": "316.35", "gstRate": "18", "quantity": "19", "description": "Warehouse handling, per pallet", "taxableValue": "3,515.00"}, {"hsn": "9965", "cgst": "2,664.00", "igst": "", "rate": "7,400.00", "sgst": "2,664.00", "gstRate": "18", "quantity": "4", "description": "Goods transport, Kochi to Thrissur", "taxableValue": "29,600.00"}]}, "question": "page 1"}]	49	2026-12-18 11:33:40.663624+00
35	4	37	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "1,287.90", "sgst": "", "total": "8,443.00", "roundOff": "0.10", "buyerGstin": "32PPPPP0000P1ZH", "invoiceDate": "09-Dec-2026", "supplierName": "Nilgiri Paper Mart", "taxableValue": "7,155.00", "invoiceNumber": "NPM-793", "placeOfSupply": "Kerala (32)", "supplierGstin": "33CCCCC0000C1ZR"}, "question": "header"}, {"answer": {"lines": [{"hsn": "3919", "cgst": "", "igst": "1,287.90", "rate": "265.00", "sgst": "", "gstRate": "18", "quantity": "27", "description": "Packing tape, 48 mm, pack of 6", "taxableValue": "7,155.00"}]}, "question": "page 1"}]	49	2026-12-18 11:33:40.727984+00
36	4	38	sample-answers	v2	[{"answer": {"cess": "", "cgst": "865.62", "igst": "", "sgst": "865.62", "total": "11,349.24", "roundOff": "", "buyerGstin": "32PPPPP0000P1ZH", "invoiceDate": "10-Dec-2026", "supplierName": "Blue Lotus Cleaning Supplies", "taxableValue": "9,618.00", "invoiceNumber": "BL-797", "placeOfSupply": "Kerala (32)", "supplierGstin": "32FFFFF0000F1Z2"}, "question": "header"}, {"answer": {"lines": [{"hsn": "3402", "cgst": "585.90", "igst": "", "rate": "465.00", "sgst": "585.90", "gstRate": "18", "quantity": "14", "description": "Floor cleaner, 5 litre", "taxableValue": "6,510.00"}, {"hsn": "3923", "cgst": "279.72", "igst": "", "rate": "148.00", "sgst": "279.72", "gstRate": "18", "quantity": "23", "description": "Garbage bags, large, pack of 30", "taxableValue": "3,108.00"}]}, "question": "page 1"}]	50	2026-12-18 11:33:40.791435+00
37	4	39	sample-answers	v2	[{"answer": {"cess": "", "cgst": "4,295.70", "igst": "", "sgst": "4,295.70", "total": "56,321.40", "roundOff": "", "buyerGstin": "32PPPPP0000P1ZH", "invoiceDate": "15/12/2026", "supplierName": "Harbour Logistics", "taxableValue": "47,730.00", "invoiceNumber": "HL805", "placeOfSupply": "Kerala (32)", "supplierGstin": "32EEEEE0000E1ZB"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9965", "cgst": "3,996.00", "igst": "", "rate": "7,400.00", "sgst": "3,996.00", "gstRate": "18", "quantity": "6", "description": "Goods transport, Kochi to Thrissur", "taxableValue": "44,400.00"}, {"hsn": "9967", "cgst": "299.70", "igst": "", "rate": "185.00", "sgst": "299.70", "gstRate": "18", "quantity": "18", "description": "Warehouse handling, per pallet", "taxableValue": "3,330.00"}]}, "question": "page 1"}]	54	2026-12-18 11:33:40.856844+00
38	5	40	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "4,499.00", "sgst": "", "total": "29,739.00", "roundOff": "", "buyerGstin": "29QQQQQ0000Q1ZV", "invoiceDate": "04-Dec-2026", "supplierName": "Nilgiri Paper Mart", "taxableValue": "25,240.00", "invoiceNumber": "NPM-824", "placeOfSupply": "Karnataka (29)", "supplierGstin": "33CCCCC0000C1ZR"}, "question": "header"}, {"answer": {"lines": [{"hsn": "4802", "cgst": "", "igst": "3,207.60", "rate": "1,980.00", "sgst": "", "gstRate": "18", "quantity": "9", "description": "A4 copier paper, 75 gsm, box of 10", "taxableValue": "17,820.00"}, {"hsn": "3919", "cgst": "", "igst": "954.00", "rate": "265.00", "sgst": "", "gstRate": "18", "quantity": "20", "description": "Packing tape, 48 mm, pack of 6", "taxableValue": "5,300.00"}, {"hsn": "4819", "cgst": "", "igst": "17.00", "rate": "42.50", "sgst": "", "gstRate": "5", "quantity": "8", "description": "Corrugated carton, 18 x 12 x 12", "taxableValue": "340.00"}, {"hsn": "3921", "cgst": "", "igst": "320.40", "rate": "890.00", "sgst": "", "gstRate": "18", "quantity": "2", "description": "Bubble wrap roll, 50 m", "taxableValue": "1,780.00"}]}, "question": "page 1"}]	10	2026-12-18 11:33:41.882082+00
39	5	41	sample-answers	v2	[{"answer": {"cess": "", "cgst": "1,233.00", "igst": "", "sgst": "1,233.00", "total": "16,166.00", "roundOff": "", "buyerGstin": "29QQQQQ0000Q1ZV", "invoiceDate": "09-Dec-2026", "supplierName": "Deccan Office Systems", "taxableValue": "13,700.00", "invoiceNumber": "DOS/2026/843", "placeOfSupply": "Karnataka (29)", "supplierGstin": "29DDDDD0000D1Z7"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9401", "cgst": "1,233.00", "igst": "", "rate": "6,850.00", "sgst": "1,233.00", "gstRate": "18", "quantity": "2", "description": "Office chair, mesh back", "taxableValue": "13,700.00"}]}, "question": "page 1"}]	50	2026-12-18 11:33:41.943156+00
40	5	42	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "2,419.20", "sgst": "", "total": "15,859.00", "roundOff": "-0.20", "buyerGstin": "29QQQQQ0000Q1ZV", "invoiceDate": "12/12/2026", "supplierName": "Konkan Steel Traders", "taxableValue": "13,440.00", "invoiceNumber": "KST/848/26", "placeOfSupply": "Karnataka (29)", "supplierGstin": "27JJJJJ0000J1ZQ"}, "question": "header"}, {"answer": {"lines": [{"hsn": "7306", "cgst": "", "igst": "2,419.20", "rate": "1,120.00", "sgst": "", "gstRate": "18", "quantity": "12", "description": "MS square tube, 25 mm, 6 m", "taxableValue": "13,440.00"}]}, "question": "page 1"}]	56	2026-12-18 11:33:42.012894+00
41	6	43	sample-answers	v2	[{"answer": {"cess": "", "cgst": "", "igst": "5,557.50", "sgst": "", "total": "36,433.00", "roundOff": "0.50", "buyerGstin": "32RRRRR0000R1ZZ", "invoiceDate": "02/12/2026", "supplierName": "Konkan Steel Traders", "taxableValue": "30,875.00", "invoiceNumber": "KST/853/26", "placeOfSupply": "Kerala (32)", "supplierGstin": "27JJJJJ0000J1ZQ"}, "question": "header"}, {"answer": {"lines": [{"hsn": "7326", "cgst": "", "igst": "1,109.70", "rate": "685.00", "sgst": "", "gstRate": "18", "quantity": "9", "description": "Steel shelf panel", "taxableValue": "6,165.00"}, {"hsn": "7306", "cgst": "", "igst": "1,612.80", "rate": "1,120.00", "sgst": "", "gstRate": "18", "quantity": "8", "description": "MS square tube, 25 mm, 6 m", "taxableValue": "8,960.00"}, {"hsn": "7308", "cgst": "", "igst": "2,835.00", "rate": "3,150.00", "sgst": "", "gstRate": "18", "quantity": "5", "description": "Slotted angle rack, 6 ft", "taxableValue": "15,750.00"}]}, "question": "page 1"}]	11	2026-12-18 11:33:43.038898+00
42	6	44	sample-answers	v2	[{"answer": {"cess": "", "cgst": "1,992.87", "igst": "", "sgst": "1,992.87", "total": "26,129.00", "roundOff": "0.26", "buyerGstin": "32RRRRR0000R1ZZ", "invoiceDate": "05/12/2026", "supplierName": "Thrissur Tools and Hardware", "taxableValue": "22,143.00", "invoiceNumber": "TTH-862", "placeOfSupply": "Kerala (32)", "supplierGstin": "32KKKKK0000K1ZQ"}, "question": "header"}, {"answer": {"lines": [{"hsn": "7318", "cgst": "69.12", "igst": "", "rate": "96.00", "sgst": "69.12", "gstRate": "18", "quantity": "8", "description": "Wall plugs and screws, box", "taxableValue": "768.00"}, {"hsn": "7616", "cgst": "1,923.75", "igst": "", "rate": "4,275.00", "sgst": "1,923.75", "gstRate": "18", "quantity": "5", "description": "Aluminium ladder, 8 step", "taxableValue": "21,375.00"}]}, "question": "page 1"}]	25	2026-12-18 11:33:43.09294+00
43	6	45	sample-answers	v2	[{"answer": {"cess": "", "cgst": "2,314.35", "igst": "", "sgst": "2,314.35", "total": "30,343.70", "roundOff": "", "buyerGstin": "32RRRRR0000R1ZZ", "invoiceDate": "11/12/2026", "supplierName": "Harbour Logistics", "taxableValue": "25,715.00", "invoiceNumber": "HL867", "placeOfSupply": "Kerala (32)", "supplierGstin": "32EEEEE0000E1ZB"}, "question": "header"}, {"answer": {"lines": [{"hsn": "9967", "cgst": "316.35", "igst": "", "rate": "185.00", "sgst": "316.35", "gstRate": "18", "quantity": "19", "description": "Warehouse handling, per pallet", "taxableValue": "3,515.00"}, {"hsn": "9965", "cgst": "1,998.00", "igst": "", "rate": "7,400.00", "sgst": "1,998.00", "gstRate": "18", "quantity": "3", "description": "Goods transport, Kochi to Thrissur", "taxableValue": "22,200.00"}]}, "question": "page 1"}]	65	2026-12-18 11:33:43.175239+00
44	6	46	sample-answers	v2	[{"answer": {"cess": "", "cgst": "2,208.60", "igst": "", "sgst": "2,208.60", "total": "28,957.20", "roundOff": "", "buyerGstin": "32RRRRR0000R1ZZ", "invoiceDate": "16-Dec-2026", "supplierName": "Western Ghats Printers", "taxableValue": "24,540.00", "invoiceNumber": "WGP/873", "placeOfSupply": "Kerala (32)", "supplierGstin": "32GGGGG0000G1ZT"}, "question": "header"}, {"answer": {"lines": [{"hsn": "4821", "cgst": "631.80", "igst": "", "rate": "540.00", "sgst": "631.80", "gstRate": "18", "quantity": "13", "description": "Product labels, roll of 1,000", "taxableValue": "7,020.00"}, {"hsn": "4820", "cgst": "1,576.80", "igst": "", "rate": "1,460.00", "sgst": "1,576.80", "gstRate": "18", "quantity": "12", "description": "Bill books, 100 leaves, set of 20", "taxableValue": "17,520.00"}]}, "question": "page 1"}]	57	2026-12-18 11:33:43.246123+00
\.


--
-- Data for Name: field_correction; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.field_correction (id, client_id, invoice_id, field_path, ai_value, corrected_value, corrected_at) FROM stdin;
\.


--
-- Data for Name: filing_period; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.filing_period (id, client_id, period, status, created_at) FROM stdin;
1	1	2026-11	OPEN	2026-12-18 11:33:31.592866+00
2	1	2026-12	OPEN	2026-12-18 11:33:35.191211+00
3	2	2026-12	OPEN	2026-12-18 11:33:37.394495+00
4	3	2026-12	OPEN	2026-12-18 11:33:38.501537+00
5	4	2026-12	OPEN	2026-12-18 11:33:39.8553+00
6	5	2026-12	OPEN	2026-12-18 11:33:40.963565+00
7	6	2026-12	OPEN	2026-12-18 11:33:42.344641+00
\.


--
-- Data for Name: flyway_schema_history; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.flyway_schema_history (installed_rank, version, description, type, script, checksum, installed_by, installed_on, execution_time, success) FROM stdin;
1	1	initial schema	SQL	V1__initial_schema.sql	-1192555276	invoices	2026-12-18 17:03:29.687367	52	t
2	2	one active job per document	SQL	V2__one_active_job_per_document.sql	1198086193	invoices	2026-12-18 17:03:29.776032	7	t
3	3	buyer gstin	SQL	V3__buyer_gstin.sql	-2024378748	invoices	2026-12-18 17:03:29.792959	2	t
4	4	left out	SQL	V4__left_out.sql	-1693341747	invoices	2026-12-18 17:03:29.802983	5	t
\.


--
-- Data for Name: invoice; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.invoice (id, client_id, document_id, supplier_gstin, supplier_name, invoice_number, invoice_date, place_of_supply, taxable_value, cgst, sgst, igst, cess, round_off, total, financial_year, status, version, created_at, updated_at, buyer_gstin) FROM stdin;
12	1	12	29DDDDD0000D1Z7	Deccan Office Systems	DOS/2026/545	2026-12-04	32	144650.00	0.00	0.00	26037.00	0.00	0.00	170687.00	2026-27	NEEDS_REVIEW	0	2026-12-18 11:33:36.236446+00	2026-12-18 11:33:36.236446+00	32AAAAA0000A1ZB
14	1	14	32KKKKK0000K1ZQ	Thrissur Tools and Hardware	TTH-560	2026-12-07	32	38700.00	3483.00	3483.00	0.00	0.00	0.00	45666.00	2026-27	NEEDS_REVIEW	0	2026-12-18 11:33:36.381939+00	2026-12-18 11:33:36.381939+00	32AAAAA0000A1ZB
17	1	17	36HHHHH0000H1ZC	Orbit Telecom Services	OTS26583	2026-12-09	32	12748.00	0.00	0.00	2294.64	0.00	0.00	15042.64	2026-27	NEEDS_REVIEW	0	2026-12-18 11:33:36.620227+00	2026-12-18 11:33:36.620227+00	32MMMMM0000M1Z8
18	1	18	32GGGGG0000G1ZT	Western Ghats Printers	WGP/591	2026-12-10	32	49910.00	4491.90	4491.90	0.00	0.00	0.00	58893.80	2026-27	CLEAN	0	2026-12-18 11:33:36.689001+00	2026-12-18 11:33:36.689001+00	32AAAAA0000A1ZB
19	1	19	32BBBBB0000B1Z2	Backwater Electricals	BWE/26-27/599	2026-12-11	32	6702.00	603.18	603.18	0.00	0.00	-0.36	7908.00	2026-27	CLEAN	0	2026-12-18 11:33:36.76777+00	2026-12-18 11:33:36.76777+00	32AAAAA0000A1ZB
20	1	20	32FFFFF0000F1Z2	Blue Lotus Cleaning Supplies	BL-529	2026-12-03	32	1184.00	106.56	106.56	0.00	0.00	0.00	1397.12	2026-27	NEEDS_REVIEW	0	2026-12-18 11:33:36.840105+00	2026-12-18 11:33:36.840105+00	32AAAAA0000A1ZB
21	1	21	33CCCCC0000C1ZR	Nilgiri Paper Mart	NPM-610	2026-12-14	32	30880.00	2779.20	2779.20	0.00	0.00	-0.40	36438.00	2026-27	NEEDS_REVIEW	0	2026-12-18 11:33:36.912208+00	2026-12-18 11:33:36.912208+00	32AAAAA0000A1ZB
22	1	22	27JJJJJ0000J1ZQ	Konkan Steel Traders	KST/613/26	2026-12-15	32	21660.00	0.00	0.00	3898.80	0.00	0.20	25559.00	2026-27	CLEAN	0	2026-12-18 11:33:36.980501+00	2026-12-18 11:33:36.980501+00	32AAAAA0000A1ZB
23	1	25	32LLLLL0000L1ZH	Green Valley Pantry	GVP/664	2026-12-17	32	11855.00	296.38	296.38	0.00	0.00	0.00	12447.76	2026-27	CLEAN	0	2026-12-18 11:33:37.029886+00	2026-12-18 11:33:37.029886+00	32AAAAA0000A1ZB
30	3	32	32BBBBB0000B1Z2	Backwater Electricals	BWE/26-27/732	2026-12-08	32	37201.50	3348.14	3348.14	0.00	0.00	0.22	43898.00	2026-27	CLEAN	0	2026-12-18 11:33:39.444282+00	2026-12-18 11:33:39.444282+00	32NNNNN0000N1ZZ
6	1	6	27JJJJJ0000J1ZQ	Konkan Steel Traders	KST/474/26	2026-11-19	32	25905.00	0.00	0.00	4662.90	0.00	0.10	30568.00	2026-27	EXPORTED	2	2026-12-18 11:33:33.844737+00	2026-12-18 11:33:34.481819+00	32AAAAA0000A1ZB
2	1	2	29DDDDD0000D1Z7	Deccan Office Systems	DOS/2026/434	2026-11-05	32	62000.00	0.00	0.00	11160.00	0.00	0.00	73160.00	2026-27	EXPORTED	2	2026-12-18 11:33:33.487802+00	2026-12-18 11:33:34.481819+00	32AAAAA0000A1ZB
1	1	1	32BBBBB0000B1Z2	Backwater Electricals	BWE/26-27/427	2026-11-03	32	27251.00	2452.59	2452.59	0.00	0.00	-0.18	32156.00	2026-27	EXPORTED	2	2026-12-18 11:33:33.322767+00	2026-12-18 11:33:34.481819+00	32AAAAA0000A1ZB
4	1	4	32EEEEE0000E1ZB	Harbour Logistics	HL457	2026-11-11	32	4810.00	432.90	432.90	0.00	0.00	0.00	5675.80	2026-27	EXPORTED	2	2026-12-18 11:33:33.710892+00	2026-12-18 11:33:34.481819+00	32AAAAA0000A1ZB
3	1	3	32FFFFF0000F1Z2	Blue Lotus Cleaning Supplies	BL-450	2026-11-08	32	3953.00	355.77	355.77	0.00	0.00	0.00	4664.54	2026-27	EXPORTED	2	2026-12-18 11:33:33.58377+00	2026-12-18 11:33:34.481819+00	32AAAAA0000A1ZB
5	1	5	32GGGGG0000G1ZT	Western Ghats Printers	WGP/471	2026-11-14	32	1080.00	97.20	97.20	0.00	0.00	0.00	1274.40	2026-27	EXPORTED	2	2026-12-18 11:33:33.764028+00	2026-12-18 11:33:34.481819+00	32AAAAA0000A1ZB
7	1	7	32LLLLL0000L1ZH	Green Valley Pantry	GVP/487	2026-11-22	32	17245.00	431.13	431.13	0.00	0.00	0.00	18107.26	2026-27	EXPORTED	2	2026-12-18 11:33:33.915568+00	2026-12-18 11:33:34.481819+00	32AAAAA0000A1ZB
8	1	8	36HHHHH0000H1ZC	Orbit Telecom Services	OTS26496	2026-11-27	32	3500.00	0.00	0.00	630.00	0.00	0.00	4130.00	2026-27	EXPORTED	2	2026-12-18 11:33:33.987497+00	2026-12-18 11:33:34.481819+00	32AAAAA0000A1ZB
31	3	33	36HHHHH0000H1ZC	Orbit Telecom Services	OTS26740	2026-12-09	32	2998.00	0.00	0.00	539.64	0.00	0.00	3537.64	2026-27	CLEAN	0	2026-12-18 11:33:39.506116+00	2026-12-18 11:33:39.506116+00	32NNNNN0000N1ZZ
9	1	9	32BBBBB0000B1Z2	Backwater Electricals	BWE/26-27/511	2026-12-01	32	69235.00	6231.15	6231.15	0.00	0.00	-0.30	81697.00	2026-27	APPROVED	1	2026-12-18 11:33:36.046205+00	2026-12-18 11:33:37.237137+00	32AAAAA0000A1ZB
16	1	16	27JJJJJ0000J1ZQ	Konkan Steel Traders	KST/580/26	2026-12-08	32	18900.00	0.00	0.00	3402.00	0.00	0.00	22302.00	2026-27	APPROVED	1	2026-12-18 11:33:36.542326+00	2026-12-18 11:33:37.373737+00	32AAAAA0000A1ZB
10	1	10	33CCCCC0000C1ZR	Nilgiri Paper Mart	NPM-515	2026-12-02	32	4450.00	0.00	0.00	801.00	0.00	0.00	5251.00	2026-27	APPROVED	1	2026-12-18 11:33:36.11618+00	2026-12-18 11:33:37.263356+00	32AAAAA0000A1ZB
26	2	28	36HHHHH0000H1ZC	Orbit Telecom Services	OTS26699	2026-12-09	32	8994.00	0.00	0.00	1618.92	0.00	0.00	10612.92	2026-27	CLEAN	0	2026-12-18 11:33:38.195072+00	2026-12-18 11:33:38.195072+00	32MMMMM0000M1Z8
11	1	11	32FFFFF0000F1Z2	Blue Lotus Cleaning Supplies	BL-529	2026-12-03	32	1184.00	106.56	106.56	0.00	0.00	0.00	1397.12	2026-27	APPROVED	1	2026-12-18 11:33:36.179527+00	2026-12-18 11:33:37.298205+00	32AAAAA0000A1ZB
27	2	29	32EEEEE0000E1ZB	Harbour Logistics	HL712	2026-12-13	32	39775.00	3579.75	3579.75	0.00	0.00	0.00	46934.50	2026-27	NEEDS_REVIEW	0	2026-12-18 11:33:38.264781+00	2026-12-18 11:33:38.264781+00	32MMMMM0000M1Z8
28	2	30	32FFFFF0000F1Z2	Blue Lotus Cleaning Supplies	BL-722	2026-12-15	32	1395.00	125.55	125.55	0.00	0.00	0.00	1646.10	2026-27	CLEAN	0	2026-12-18 11:33:38.338459+00	2026-12-18 11:33:38.338459+00	32MMMMM0000M1Z8
13	1	13	32EEEEE0000E1ZB	Harbour Logistics	HL550	2026-12-05	32	1480.00	133.20	133.20	0.00	0.00	0.00	1746.40	2026-27	APPROVED	1	2026-12-18 11:33:36.30747+00	2026-12-18 11:33:37.322522+00	32AAAAA0000A1ZB
32	3	34	32FFFFF0000F1Z2	Blue Lotus Cleaning Supplies	BL-755	2026-12-12	32	12156.00	780.74	780.74	0.00	0.00	0.00	13717.48	2026-27	CLEAN	0	2026-12-18 11:33:39.574303+00	2026-12-18 11:33:39.574303+00	32NNNNN0000N1ZZ
15	1	15	32LLLLL0000L1ZH	Green Valley Pantry	GVP/576	2026-12-07	32	16040.00	401.00	401.00	0.00	0.00	0.00	16842.00	2026-27	APPROVED	1	2026-12-18 11:33:36.4716+00	2026-12-18 11:33:37.348252+00	32AAAAA0000A1ZB
24	2	26	33CCCCC0000C1ZR	Nilgiri Paper Mart	NPM-683	2026-12-02	32	170.00	0.00	0.00	8.50	0.00	0.50	179.00	2026-27	APPROVED	1	2026-12-18 11:33:38.058927+00	2026-12-18 11:33:38.445367+00	32MMMMM0000M1Z8
35	4	37	33CCCCC0000C1ZR	Nilgiri Paper Mart	NPM-793	2026-12-09	32	7155.00	0.00	0.00	1287.90	0.00	0.10	8443.00	2026-27	CLEAN	0	2026-12-18 11:33:40.727984+00	2026-12-18 11:33:40.727984+00	32PPPPP0000P1ZH
25	2	27	32GGGGG0000G1ZT	Western Ghats Printers	WGP/686	2026-12-06	32	26250.00	2362.50	2362.50	0.00	0.00	0.00	30975.00	2026-27	APPROVED	1	2026-12-18 11:33:38.126458+00	2026-12-18 11:33:38.482094+00	32MMMMM0000M1Z8
29	3	31	29DDDDD0000D1Z7	Deccan Office Systems	DOS/2026/725	2026-12-03	32	13700.00	0.00	0.00	2466.00	0.00	0.00	16166.00	2026-27	CLEAN	0	2026-12-18 11:33:39.373328+00	2026-12-18 11:33:39.373328+00	32NNNNN0000N1ZZ
36	4	38	32FFFFF0000F1Z2	Blue Lotus Cleaning Supplies	BL-797	2026-12-10	32	9618.00	865.62	865.62	0.00	0.00	0.00	11349.24	2026-27	NEEDS_REVIEW	0	2026-12-18 11:33:40.791435+00	2026-12-18 11:33:40.791435+00	32PPPPP0000P1ZH
37	4	39	32EEEEE0000E1ZB	Harbour Logistics	HL805	2026-12-15	32	47730.00	4295.70	4295.70	0.00	0.00	0.00	56321.40	2026-27	CLEAN	0	2026-12-18 11:33:40.856844+00	2026-12-18 11:33:40.856844+00	32PPPPP0000P1ZH
33	4	35	32EEEEE0000E1ZB	Harbour Logistics	HL758	2026-12-01	32	46990.00	4229.10	4229.10	0.00	0.00	0.00	55448.20	2026-27	APPROVED	1	2026-12-18 11:33:40.602489+00	2026-12-18 11:33:40.924405+00	32PPPPP0000P1ZH
34	4	36	32EEEEE0000E1ZB	Harbour Logistics	HL775	2026-12-08	32	33115.00	2980.35	2980.35	0.00	0.00	0.00	39075.70	2026-27	APPROVED	1	2026-12-18 11:33:40.663624+00	2026-12-18 11:33:40.946331+00	32PPPPP0000P1ZH
40	5	42	27JJJJJ0000J1ZQ	Konkan Steel Traders	KST/848/26	2026-12-12	29	13440.00	0.00	0.00	2419.20	0.00	-0.20	15859.00	2026-27	CLEAN	0	2026-12-18 11:33:42.012894+00	2026-12-18 11:33:42.012894+00	29QQQQQ0000Q1ZV
41	6	43	27JJJJJ0000J1ZQ	Konkan Steel Traders	KST/853/26	2026-12-02	32	30875.00	0.00	0.00	5557.50	0.00	0.50	36433.00	2026-27	CLEAN	0	2026-12-18 11:33:43.038898+00	2026-12-18 11:33:43.038898+00	32RRRRR0000R1ZZ
42	6	44	32KKKKK0000K1ZQ	Thrissur Tools and Hardware	TTH-862	2026-12-05	32	22143.00	1992.87	1992.87	0.00	0.00	0.26	26129.00	2026-27	CLEAN	0	2026-12-18 11:33:43.09294+00	2026-12-18 11:33:43.09294+00	32RRRRR0000R1ZZ
38	5	40	33CCCCC0000C1ZR	Nilgiri Paper Mart	NPM-824	2026-12-04	29	25240.00	0.00	0.00	4499.00	0.00	0.00	29739.00	2026-27	APPROVED	1	2026-12-18 11:33:41.882082+00	2026-12-18 11:33:42.287425+00	29QQQQQ0000Q1ZV
39	5	41	29DDDDD0000D1Z7	Deccan Office Systems	DOS/2026/843	2026-12-09	29	13700.00	1233.00	1233.00	0.00	0.00	0.00	16166.00	2026-27	APPROVED	1	2026-12-18 11:33:41.943156+00	2026-12-18 11:33:42.319355+00	29QQQQQ0000Q1ZV
43	6	45	32EEEEE0000E1ZB	Harbour Logistics	HL867	2026-12-11	32	25715.00	2314.35	2314.35	0.00	0.00	0.00	30343.70	2026-27	CLEAN	0	2026-12-18 11:33:43.175239+00	2026-12-18 11:33:43.175239+00	32RRRRR0000R1ZZ
44	6	46	32GGGGG0000G1ZT	Western Ghats Printers	WGP/873	2026-12-16	32	24540.00	2208.60	2208.60	0.00	0.00	0.00	28957.20	2026-27	CLEAN	0	2026-12-18 11:33:43.246123+00	2026-12-18 11:33:43.246123+00	32RRRRR0000R1ZZ
\.


--
-- Data for Name: invoice_line; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.invoice_line (id, client_id, invoice_id, line_number, description, hsn_sac, quantity, rate, taxable_value, gst_rate, cgst, sgst, igst, cess) FROM stdin;
15	1	1	1	Ceiling fan, 1200 mm	8414	10.000	2390.0000	23900.00	18.00	2151.00	2151.00	\N	\N
16	1	1	2	MCB distribution box, 8 way	8537	2.000	1675.5000	3351.00	18.00	301.59	301.59	\N	\N
17	1	2	1	Office chair, mesh back	9401	5.000	6850.0000	34250.00	18.00	\N	\N	6165.00	\N
18	1	2	2	Steel filing cabinet, 4 drawer	9403	3.000	9250.0000	27750.00	18.00	\N	\N	4995.00	\N
19	1	3	1	Floor cleaner, 5 litre	3402	5.000	465.0000	2325.00	18.00	209.25	209.25	\N	\N
20	1	3	2	Garbage bags, large, pack of 30	3923	11.000	148.0000	1628.00	18.00	146.52	146.52	\N	\N
21	1	4	1	Warehouse handling, per pallet	9967	26.000	185.0000	4810.00	18.00	432.90	432.90	\N	\N
22	1	5	1	Product labels, roll of 1,000	4821	2.000	540.0000	1080.00	18.00	97.20	97.20	\N	\N
23	1	6	1	MS square tube, 25 mm, 6 m	7306	12.000	1120.0000	13440.00	18.00	\N	\N	2419.20	\N
24	1	6	2	Slotted angle rack, 6 ft	7308	2.000	3150.0000	6300.00	18.00	\N	\N	1134.00	\N
25	1	6	3	Steel shelf panel	7326	9.000	685.0000	6165.00	18.00	\N	\N	1109.70	\N
26	1	7	1	Cane sugar, 5 kg	1701	29.000	245.0000	7105.00	5.00	177.63	177.63	\N	\N
27	1	7	2	Filter coffee powder, 1 kg	0901	13.000	780.0000	10140.00	5.00	253.50	253.50	\N	\N
28	1	8	1	Static IP address, one month	9984	14.000	250.0000	3500.00	18.00	\N	\N	630.00	\N
35	1	12	1	Office chair, mesh back	9401	\N	6850.0000	34250.00	18.00	\N	\N	6165.00	\N
36	1	12	2	Height adjustable desk, 1.4 m	9403	6.000	18400.0000	110400.00	18.00	\N	\N	19872.00	\N
38	1	14	1	Cordless drill, 18 V	8467	4.000	5400.0000	21600.00	18.00	1944.00	1944.00	\N	\N
39	1	14	2	Aluminium ladder, 8 step	7616	6.000	4275.0000	17100.00	18.00	1539.00	1539.00	\N	\N
43	1	17	1	Broadband, 200 Mbps, one month	9984	2.000	1499.0000	2998.00	18.00	\N	\N	539.64	\N
44	1	17	2	Static IP address, one month	9984	39.000	250.0000	9750.00	18.00	\N	\N	1755.00	\N
45	1	18	1	Bill books, 100 leaves, set of 20	4820	2.000	1460.0000	2920.00	18.00	262.80	262.80	\N	\N
46	1	18	2	Product labels, roll of 1,000	4821	6.000	540.0000	3240.00	18.00	291.60	291.60	\N	\N
47	1	18	3	Shop signboard, 8 x 3 ft	9405	5.000	8750.0000	43750.00	18.00	3937.50	3937.50	\N	\N
48	1	19	1	MCB distribution box, 8 way	8537	4.000	1675.5000	6702.00	18.00	603.18	603.18	\N	\N
49	1	20	1	Garbage bags, large, pack of 30	3923	8.000	148.0000	1184.00	18.00	106.56	106.56	\N	\N
50	1	21	1	A4 copier paper, 75 gsm, box of 10	4802	12.000	1980.0000	23760.00	18.00	2138.40	2138.40	\N	\N
51	1	21	2	Bubble wrap roll, 50 m	3921	8.000	890.0000	7120.00	18.00	640.80	640.80	\N	\N
52	1	22	1	MS square tube, 25 mm, 6 m	7306	12.000	1120.0000	13440.00	18.00	\N	\N	2419.20	\N
53	1	22	2	Steel shelf panel	7326	12.000	685.0000	8220.00	18.00	\N	\N	1479.60	\N
54	1	23	1	Filter coffee powder, 1 kg	0901	13.000	780.0000	10140.00	5.00	253.50	253.50	\N	\N
55	1	23	2	Cane sugar, 5 kg	1701	7.000	245.0000	1715.00	5.00	42.88	42.88	\N	\N
56	1	9	1	Copper wire, 2.5 sq mm, 90 m	8544	4.000	2140.0000	8560.00	18.00	770.40	770.40	\N	\N
57	1	9	2	LED panel light, 40 W	9405	10.000	1285.0000	12850.00	18.00	1156.50	1156.50	\N	\N
58	1	9	3	MCB distribution box, 8 way	8537	10.000	1675.5000	16755.00	18.00	1507.95	1507.95	\N	\N
59	1	9	4	Ceiling fan, 1200 mm	8414	13.000	2390.0000	31070.00	18.00	2796.30	2796.30	\N	\N
60	1	10	1	Bubble wrap roll, 50 m	3921	5.000	890.0000	4450.00	18.00	\N	\N	801.00	\N
61	1	11	1	Garbage bags, large, pack of 30	3923	8.000	148.0000	1184.00	18.00	106.56	106.56	\N	\N
62	1	13	1	Warehouse handling, per pallet	9967	8.000	185.0000	1480.00	18.00	133.20	133.20	\N	\N
63	1	15	1	Cane sugar, 5 kg	1701	40.000	245.0000	9800.00	5.00	245.00	245.00	\N	\N
64	1	15	2	Filter coffee powder, 1 kg	0901	8.000	780.0000	6240.00	5.00	156.00	156.00	\N	\N
65	1	16	1	Slotted angle rack, 6 ft	7308	6.000	3150.0000	18900.00	18.00	\N	\N	3402.00	\N
68	2	26	1	Broadband, 200 Mbps, one month	9984	6.000	1499.0000	8994.00	18.00	\N	\N	1618.92	\N
69	2	27	1	Warehouse handling, per pallet	9967	\N	185.0000	2775.00	18.00	249.75	249.75	\N	\N
70	2	27	2	Goods transport, Kochi to Thrissur	9965	5.000	7400.0000	37000.00	18.00	3330.00	3330.00	\N	\N
71	2	28	1	Floor cleaner, 5 litre	3402	3.000	465.0000	1395.00	18.00	125.55	125.55	\N	\N
72	2	24	1	Corrugated carton, 18 x 12 x 12	4819	4.000	42.5000	170.00	5.00	\N	\N	8.50	\N
73	2	25	1	Shop signboard, 8 x 3 ft	9405	3.000	8750.0000	26250.00	18.00	2362.50	2362.50	\N	\N
74	3	29	1	Office chair, mesh back	9401	2.000	6850.0000	13700.00	18.00	\N	\N	2466.00	\N
75	3	30	1	LED panel light, 40 W	9405	12.000	1285.0000	15420.00	18.00	1387.80	1387.80	\N	\N
76	3	30	2	MCB distribution box, 8 way	8537	13.000	1675.5000	21781.50	18.00	1960.34	1960.34	\N	\N
77	3	31	1	Broadband, 200 Mbps, one month	9984	2.000	1499.0000	2998.00	18.00	\N	\N	539.64	\N
78	3	32	1	Floor cleaner, 5 litre	3402	4.000	465.0000	1860.00	18.00	167.40	167.40	\N	\N
79	3	32	2	Microfibre mop set	9603	5.000	720.0000	3600.00	5.00	90.00	90.00	\N	\N
80	3	32	3	Hand wash refill, 5 litre	3401	2.000	610.0000	1220.00	5.00	30.50	30.50	\N	\N
81	3	32	4	Garbage bags, large, pack of 30	3923	37.000	148.0000	5476.00	18.00	492.84	492.84	\N	\N
91	4	33	1	Warehouse handling, per pallet	9967	14.000	185.0000	2590.00	18.00	233.10	233.10	\N	\N
92	4	33	2	Goods transport, Kochi to Thrissur	9965	6.000	7400.0000	44400.00	18.00	3996.00	3996.00	\N	\N
93	4	34	1	Warehouse handling, per pallet	9967	19.000	185.0000	3515.00	18.00	316.35	316.35	\N	\N
86	4	35	1	Packing tape, 48 mm, pack of 6	3919	27.000	265.0000	7155.00	18.00	\N	\N	1287.90	\N
87	4	36	1	Floor cleaner, 5 litre	3402	14.000	465.0000	6510.00	18.00	585.90	585.90	\N	\N
88	4	36	2	Garbage bags, large, pack of 30	3923	23.000	148.0000	3108.00	18.00	279.72	279.72	\N	\N
89	4	37	1	Goods transport, Kochi to Thrissur	9965	6.000	7400.0000	44400.00	18.00	3996.00	3996.00	\N	\N
90	4	37	2	Warehouse handling, per pallet	9967	18.000	185.0000	3330.00	18.00	299.70	299.70	\N	\N
100	5	40	1	MS square tube, 25 mm, 6 m	7306	12.000	1120.0000	13440.00	18.00	\N	\N	2419.20	\N
106	6	41	1	Steel shelf panel	7326	9.000	685.0000	6165.00	18.00	\N	\N	1109.70	\N
107	6	41	2	MS square tube, 25 mm, 6 m	7306	8.000	1120.0000	8960.00	18.00	\N	\N	1612.80	\N
108	6	41	3	Slotted angle rack, 6 ft	7308	5.000	3150.0000	15750.00	18.00	\N	\N	2835.00	\N
109	6	42	1	Wall plugs and screws, box	7318	8.000	96.0000	768.00	18.00	69.12	69.12	\N	\N
110	6	42	2	Aluminium ladder, 8 step	7616	5.000	4275.0000	21375.00	18.00	1923.75	1923.75	\N	\N
111	6	43	1	Warehouse handling, per pallet	9967	19.000	185.0000	3515.00	18.00	316.35	316.35	\N	\N
112	6	43	2	Goods transport, Kochi to Thrissur	9965	3.000	7400.0000	22200.00	18.00	1998.00	1998.00	\N	\N
113	6	44	1	Product labels, roll of 1,000	4821	13.000	540.0000	7020.00	18.00	631.80	631.80	\N	\N
114	6	44	2	Bill books, 100 leaves, set of 20	4820	12.000	1460.0000	17520.00	18.00	1576.80	1576.80	\N	\N
94	4	34	2	Goods transport, Kochi to Thrissur	9965	4.000	7400.0000	29600.00	18.00	2664.00	2664.00	\N	\N
101	5	38	1	A4 copier paper, 75 gsm, box of 10	4802	9.000	1980.0000	17820.00	18.00	\N	\N	3207.60	\N
102	5	38	2	Packing tape, 48 mm, pack of 6	3919	20.000	265.0000	5300.00	18.00	\N	\N	954.00	\N
103	5	38	3	Corrugated carton, 18 x 12 x 12	4819	8.000	42.5000	340.00	5.00	\N	\N	17.00	\N
104	5	38	4	Bubble wrap roll, 50 m	3921	2.000	890.0000	1780.00	18.00	\N	\N	320.40	\N
105	5	39	1	Office chair, mesh back	9401	2.000	6850.0000	13700.00	18.00	1233.00	1233.00	\N	\N
\.


--
-- Data for Name: job; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.job (id, client_id, document_id, status, attempts, locked_at, run_after, last_error, created_at) FROM stdin;
1	1	1	DONE	1	\N	2026-12-18 11:33:31.794769+00	\N	2026-12-18 11:33:31.794769+00
2	1	2	DONE	1	\N	2026-12-18 11:33:31.818393+00	\N	2026-12-18 11:33:31.818393+00
3	1	3	DONE	1	\N	2026-12-18 11:33:31.841153+00	\N	2026-12-18 11:33:31.841153+00
4	1	4	DONE	1	\N	2026-12-18 11:33:31.855514+00	\N	2026-12-18 11:33:31.855514+00
5	1	5	DONE	1	\N	2026-12-18 11:33:31.866604+00	\N	2026-12-18 11:33:31.866604+00
6	1	6	DONE	1	\N	2026-12-18 11:33:31.880567+00	\N	2026-12-18 11:33:31.880567+00
7	1	7	DONE	1	\N	2026-12-18 11:33:31.893662+00	\N	2026-12-18 11:33:31.893662+00
8	1	8	DONE	1	\N	2026-12-18 11:33:31.902502+00	\N	2026-12-18 11:33:31.902502+00
9	1	9	DONE	1	\N	2026-12-18 11:33:35.508893+00	\N	2026-12-18 11:33:35.508893+00
10	1	10	DONE	1	\N	2026-12-18 11:33:35.520448+00	\N	2026-12-18 11:33:35.520448+00
11	1	11	DONE	1	\N	2026-12-18 11:33:35.533453+00	\N	2026-12-18 11:33:35.533453+00
12	1	12	DONE	1	\N	2026-12-18 11:33:35.541798+00	\N	2026-12-18 11:33:35.541798+00
13	1	13	DONE	1	\N	2026-12-18 11:33:35.549595+00	\N	2026-12-18 11:33:35.549595+00
14	1	14	DONE	1	\N	2026-12-18 11:33:35.562547+00	\N	2026-12-18 11:33:35.562547+00
15	1	15	DONE	1	\N	2026-12-18 11:33:35.572914+00	\N	2026-12-18 11:33:35.572914+00
16	1	16	DONE	1	\N	2026-12-18 11:33:35.584204+00	\N	2026-12-18 11:33:35.584204+00
17	1	17	DONE	1	\N	2026-12-18 11:33:35.591078+00	\N	2026-12-18 11:33:35.591078+00
18	1	18	DONE	1	\N	2026-12-18 11:33:35.600008+00	\N	2026-12-18 11:33:35.600008+00
19	1	19	DONE	1	\N	2026-12-18 11:33:35.606857+00	\N	2026-12-18 11:33:35.606857+00
20	1	20	DONE	1	\N	2026-12-18 11:33:35.615466+00	\N	2026-12-18 11:33:35.615466+00
21	1	21	DONE	1	\N	2026-12-18 11:33:35.622348+00	\N	2026-12-18 11:33:35.622348+00
22	1	22	DONE	1	\N	2026-12-18 11:33:35.628733+00	\N	2026-12-18 11:33:35.628733+00
23	1	23	DONE	1	\N	2026-12-18 11:33:35.636227+00	\N	2026-12-18 11:33:35.636227+00
24	1	24	DONE	1	\N	2026-12-18 11:33:35.643407+00	\N	2026-12-18 11:33:35.643407+00
25	1	25	DONE	1	\N	2026-12-18 11:33:35.650296+00	\N	2026-12-18 11:33:35.650296+00
26	2	26	DONE	1	\N	2026-12-18 11:33:37.465695+00	\N	2026-12-18 11:33:37.465695+00
27	2	27	DONE	1	\N	2026-12-18 11:33:37.474812+00	\N	2026-12-18 11:33:37.474812+00
28	2	28	DONE	1	\N	2026-12-18 11:33:37.482201+00	\N	2026-12-18 11:33:37.482201+00
29	2	29	DONE	1	\N	2026-12-18 11:33:37.488905+00	\N	2026-12-18 11:33:37.488905+00
30	2	30	DONE	1	\N	2026-12-18 11:33:37.498195+00	\N	2026-12-18 11:33:37.498195+00
31	3	31	DONE	1	\N	2026-12-18 11:33:38.580583+00	\N	2026-12-18 11:33:38.580583+00
32	3	32	DONE	1	\N	2026-12-18 11:33:38.592048+00	\N	2026-12-18 11:33:38.592048+00
33	3	33	DONE	1	\N	2026-12-18 11:33:38.599432+00	\N	2026-12-18 11:33:38.599432+00
34	3	34	DONE	1	\N	2026-12-18 11:33:38.60847+00	\N	2026-12-18 11:33:38.60847+00
35	4	35	DONE	1	\N	2026-12-18 11:33:39.937685+00	\N	2026-12-18 11:33:39.937685+00
36	4	36	DONE	1	\N	2026-12-18 11:33:39.945277+00	\N	2026-12-18 11:33:39.945277+00
37	4	37	DONE	1	\N	2026-12-18 11:33:39.953233+00	\N	2026-12-18 11:33:39.953233+00
38	4	38	DONE	1	\N	2026-12-18 11:33:39.960486+00	\N	2026-12-18 11:33:39.960486+00
39	4	39	DONE	1	\N	2026-12-18 11:33:39.967011+00	\N	2026-12-18 11:33:39.967011+00
40	5	40	DONE	1	\N	2026-12-18 11:33:41.010208+00	\N	2026-12-18 11:33:41.010208+00
41	5	41	DONE	1	\N	2026-12-18 11:33:41.024627+00	\N	2026-12-18 11:33:41.024627+00
42	5	42	DONE	1	\N	2026-12-18 11:33:41.031302+00	\N	2026-12-18 11:33:41.031302+00
43	6	43	DONE	1	\N	2026-12-18 11:33:42.418247+00	\N	2026-12-18 11:33:42.418247+00
44	6	44	DONE	1	\N	2026-12-18 11:33:42.425699+00	\N	2026-12-18 11:33:42.425699+00
45	6	45	DONE	1	\N	2026-12-18 11:33:42.433467+00	\N	2026-12-18 11:33:42.433467+00
46	6	46	DONE	1	\N	2026-12-18 11:33:42.442706+00	\N	2026-12-18 11:33:42.442706+00
\.


--
-- Data for Name: validation_issue; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.validation_issue (id, client_id, invoice_id, rule_code, severity, field, expected, actual, resolved, created_at) FROM stdin;
1	1	12	NOT_IN_DOCUMENT	ERROR	lines[1].quantity	a value printed on the invoice	50	f	2026-12-18 11:33:36.236446+00
2	1	14	LINE_AMOUNT	ERROR	lines[2].taxableValue	25650.00, which is 6 x 4275	17100.00	f	2026-12-18 11:33:36.381939+00
3	1	17	BUYER_IS_NOT_CLIENT	ERROR	buyerGstin	the client's GSTIN 32AAAAA0000A1ZB	32MMMMM0000M1Z8	f	2026-12-18 11:33:36.620227+00
4	1	20	DUPLICATE	ERROR	invoiceNumber	an invoice that is not in the books yet	BL-529 is also in blue-BL-529.pdf (December 2026)	f	2026-12-18 11:33:36.840105+00
5	1	21	TAX_TYPE	ERROR	cgst	IGST, because the supplier is in state 33 and the place of supply is 32	2779.20	f	2026-12-18 11:33:36.912208+00
6	2	27	NOT_IN_DOCUMENT	ERROR	lines[1].quantity	a value printed on the invoice	150	f	2026-12-18 11:33:38.264781+00
7	4	36	LINE_AMOUNT	ERROR	lines[2].taxableValue	3404.00, which is 23 x 148	3108.00	f	2026-12-18 11:33:40.791435+00
\.


--
-- Name: client_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.client_id_seq', 6, true);


--
-- Name: document_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.document_id_seq', 46, true);


--
-- Name: extraction_run_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.extraction_run_id_seq', 44, true);


--
-- Name: field_correction_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.field_correction_id_seq', 1, false);


--
-- Name: filing_period_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.filing_period_id_seq', 7, true);


--
-- Name: invoice_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.invoice_id_seq', 44, true);


--
-- Name: invoice_line_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.invoice_line_id_seq', 114, true);


--
-- Name: job_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.job_id_seq', 46, true);


--
-- Name: validation_issue_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.validation_issue_id_seq', 7, true);


--
-- Name: client client_gstin_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.client
    ADD CONSTRAINT client_gstin_key UNIQUE (gstin);


--
-- Name: client client_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.client
    ADD CONSTRAINT client_pkey PRIMARY KEY (id);


--
-- Name: document document_client_id_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.document
    ADD CONSTRAINT document_client_id_id_key UNIQUE (client_id, id);


--
-- Name: document document_client_id_sha256_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.document
    ADD CONSTRAINT document_client_id_sha256_key UNIQUE (client_id, sha256);


--
-- Name: document document_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.document
    ADD CONSTRAINT document_pkey PRIMARY KEY (id);


--
-- Name: extraction_run extraction_run_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.extraction_run
    ADD CONSTRAINT extraction_run_pkey PRIMARY KEY (id);


--
-- Name: field_correction field_correction_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.field_correction
    ADD CONSTRAINT field_correction_pkey PRIMARY KEY (id);


--
-- Name: filing_period filing_period_client_id_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.filing_period
    ADD CONSTRAINT filing_period_client_id_id_key UNIQUE (client_id, id);


--
-- Name: filing_period filing_period_client_id_period_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.filing_period
    ADD CONSTRAINT filing_period_client_id_period_key UNIQUE (client_id, period);


--
-- Name: filing_period filing_period_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.filing_period
    ADD CONSTRAINT filing_period_pkey PRIMARY KEY (id);


--
-- Name: flyway_schema_history flyway_schema_history_pk; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.flyway_schema_history
    ADD CONSTRAINT flyway_schema_history_pk PRIMARY KEY (installed_rank);


--
-- Name: invoice invoice_client_id_document_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.invoice
    ADD CONSTRAINT invoice_client_id_document_id_key UNIQUE (client_id, document_id);


--
-- Name: invoice invoice_client_id_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.invoice
    ADD CONSTRAINT invoice_client_id_id_key UNIQUE (client_id, id);


--
-- Name: invoice_line invoice_line_invoice_id_line_number_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.invoice_line
    ADD CONSTRAINT invoice_line_invoice_id_line_number_key UNIQUE (invoice_id, line_number);


--
-- Name: invoice_line invoice_line_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.invoice_line
    ADD CONSTRAINT invoice_line_pkey PRIMARY KEY (id);


--
-- Name: invoice invoice_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.invoice
    ADD CONSTRAINT invoice_pkey PRIMARY KEY (id);


--
-- Name: job job_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.job
    ADD CONSTRAINT job_pkey PRIMARY KEY (id);


--
-- Name: validation_issue validation_issue_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.validation_issue
    ADD CONSTRAINT validation_issue_pkey PRIMARY KEY (id);


--
-- Name: flyway_schema_history_s_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX flyway_schema_history_s_idx ON public.flyway_schema_history USING btree (success);


--
-- Name: ix_document_period_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_document_period_status ON public.document USING btree (client_id, filing_period_id, status);


--
-- Name: ix_extraction_run_document; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_extraction_run_document ON public.extraction_run USING btree (client_id, document_id);


--
-- Name: ix_field_correction_invoice; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_field_correction_invoice ON public.field_correction USING btree (client_id, invoice_id);


--
-- Name: ix_job_pending; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_job_pending ON public.job USING btree (run_after) WHERE ((status)::text = 'PENDING'::text);


--
-- Name: ix_validation_issue_invoice; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_validation_issue_invoice ON public.validation_issue USING btree (client_id, invoice_id);


--
-- Name: uq_invoice_approved; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_invoice_approved ON public.invoice USING btree (client_id, supplier_gstin, replace(upper((invoice_number)::text), ' '::text, ''::text), financial_year) WHERE ((status)::text = ANY ((ARRAY['APPROVED'::character varying, 'EXPORTED'::character varying])::text[]));


--
-- Name: uq_job_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_job_active ON public.job USING btree (document_id) WHERE ((status)::text = ANY ((ARRAY['PENDING'::character varying, 'RUNNING'::character varying])::text[]));


--
-- Name: extraction_run extraction_run_immutable; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER extraction_run_immutable BEFORE UPDATE ON public.extraction_run FOR EACH ROW EXECUTE FUNCTION public.reject_extraction_run_update();


--
-- Name: document document_client_id_filing_period_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.document
    ADD CONSTRAINT document_client_id_filing_period_id_fkey FOREIGN KEY (client_id, filing_period_id) REFERENCES public.filing_period(client_id, id);


--
-- Name: extraction_run extraction_run_client_id_document_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.extraction_run
    ADD CONSTRAINT extraction_run_client_id_document_id_fkey FOREIGN KEY (client_id, document_id) REFERENCES public.document(client_id, id);


--
-- Name: field_correction field_correction_client_id_invoice_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.field_correction
    ADD CONSTRAINT field_correction_client_id_invoice_id_fkey FOREIGN KEY (client_id, invoice_id) REFERENCES public.invoice(client_id, id);


--
-- Name: filing_period filing_period_client_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.filing_period
    ADD CONSTRAINT filing_period_client_id_fkey FOREIGN KEY (client_id) REFERENCES public.client(id);


--
-- Name: invoice invoice_client_id_document_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.invoice
    ADD CONSTRAINT invoice_client_id_document_id_fkey FOREIGN KEY (client_id, document_id) REFERENCES public.document(client_id, id);


--
-- Name: invoice_line invoice_line_client_id_invoice_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.invoice_line
    ADD CONSTRAINT invoice_line_client_id_invoice_id_fkey FOREIGN KEY (client_id, invoice_id) REFERENCES public.invoice(client_id, id);


--
-- Name: job job_client_id_document_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.job
    ADD CONSTRAINT job_client_id_document_id_fkey FOREIGN KEY (client_id, document_id) REFERENCES public.document(client_id, id);


--
-- Name: validation_issue validation_issue_client_id_invoice_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.validation_issue
    ADD CONSTRAINT validation_issue_client_id_invoice_id_fkey FOREIGN KEY (client_id, invoice_id) REFERENCES public.invoice(client_id, id);


--
-- PostgreSQL database dump complete
--

\unrestrict x6bqCEun0QHFQMG7vxN17MDcglrDdKYrmuVsrjinQR06l5bVMo8zYs9X20FeI40

