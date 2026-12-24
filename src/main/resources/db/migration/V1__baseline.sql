-- The schema as Hibernate built it before Flyway. Databases from that time are taken over as version 1 without running this.

CREATE TABLE public.consent_records (
    id uuid NOT NULL,
    granted_at timestamp(6) with time zone NOT NULL,
    method character varying(255) NOT NULL,
    purpose character varying(255) NOT NULL,
    recorded_by uuid,
    revoked_at timestamp(6) with time zone,
    revoked_by uuid,
    subject uuid NOT NULL,
    CONSTRAINT consent_records_method_check CHECK (((method)::text = 'ONE_TIME_CODE'::text)),
    CONSTRAINT consent_records_purpose_check CHECK (((purpose)::text = 'FAMILY_NOTIFICATIONS'::text))
);

CREATE TABLE public.next_of_kin (
    id uuid NOT NULL,
    consent_status character varying(255),
    created_at timestamp(6) with time zone NOT NULL,
    email character varying(255),
    first_name character varying(255) NOT NULL,
    language_preference character varying(255),
    last_name character varying(255) NOT NULL,
    patient_id uuid NOT NULL,
    phone character varying(255) NOT NULL,
    priority_order integer NOT NULL,
    relationship character varying(255) NOT NULL,
    revoked_at timestamp(6) with time zone,
    verification_attempts integer,
    verification_code_hash character varying(255),
    verification_day_start timestamp(6) with time zone,
    verification_expires_at timestamp(6) with time zone,
    verification_id uuid,
    verification_sent_at timestamp(6) with time zone,
    verifications_in_day integer,
    verified_at timestamp(6) with time zone,
    CONSTRAINT next_of_kin_consent_status_check CHECK (consent_status IN ('PENDING', 'VERIFIED', 'REVOKED')),
    CONSTRAINT next_of_kin_relationship_check CHECK (relationship IN ('SPOUSE', 'PARENT', 'CHILD', 'SIBLING', 'GUARDIAN', 'OTHER'))
);

CREATE TABLE public.outbox_events (
    id uuid NOT NULL,
    attempts integer NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    event_type character varying(255) NOT NULL,
    idempotency_key character varying(255) NOT NULL,
    last_attempt_at timestamp(6) with time zone,
    next_retry_at timestamp(6) with time zone NOT NULL,
    payload text NOT NULL,
    status character varying(255) NOT NULL,
    CONSTRAINT outbox_events_status_check CHECK (status IN ('PENDING', 'SENT', 'DELIVERED', 'FAILED', 'DEAD_LETTER'))
);

CREATE TABLE public.patients (
    id uuid NOT NULL,
    admitted_at timestamp(6) with time zone,
    bed_number character varying(255),
    date_of_birth date NOT NULL,
    discharge_note_id uuid,
    discharged_at timestamp(6) with time zone,
    discharged_by uuid,
    discharged_from_ward_id uuid,
    email character varying(255),
    first_name character varying(255) NOT NULL,
    last_name character varying(255) NOT NULL,
    phone_number character varying(255),
    photo character varying(255),
    public_id uuid NOT NULL,
    status character varying(255) NOT NULL,
    ward_id uuid,
    CONSTRAINT patients_status_check CHECK (status IN ('ADMITTED', 'DISCHARGED', 'TRANSFERRED'))
);

ALTER TABLE ONLY public.consent_records
    ADD CONSTRAINT consent_records_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.next_of_kin
    ADD CONSTRAINT next_of_kin_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.outbox_events
    ADD CONSTRAINT outbox_events_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.patients
    ADD CONSTRAINT patients_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.patients
    ADD CONSTRAINT uk8isyrjl9ji56k5uv4cgp9p2q6 UNIQUE (public_id);

ALTER TABLE ONLY public.next_of_kin
    ADD CONSTRAINT uk92d3r8brk3h9he46yw8hke8br UNIQUE (patient_id, priority_order);

ALTER TABLE ONLY public.outbox_events
    ADD CONSTRAINT ukndatjktgs02jyasj8s7onvfsb UNIQUE (idempotency_key);

CREATE INDEX idx_outbox_status_retry ON public.outbox_events USING btree (status, next_retry_at);

CREATE INDEX ix_consent_records_subject ON public.consent_records USING btree (subject);

