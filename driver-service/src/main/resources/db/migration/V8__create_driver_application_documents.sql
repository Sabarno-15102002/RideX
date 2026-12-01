
CREATE TABLE driver_application_documents (
    id UUID PRIMARY KEY,

    application_id UUID NOT NULL,

    document_type VARCHAR(50) NOT NULL,

    object_key VARCHAR(500) NOT NULL UNIQUE,

    original_filename VARCHAR(255) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    file_size BIGINT NOT NULL,

    verification_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',

    reviewer_notes VARCHAR(1000),

    reviewed_by UUID,
    reviewed_at TIMESTAMP WITH TIME ZONE,

    uploaded_at TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT fk_application_documents_application
        FOREIGN KEY (application_id)
        REFERENCES driver_applications(id)
        ON DELETE CASCADE,

    CONSTRAINT chk_document_type
        CHECK (
            document_type IN (
                'DRIVING_LICENSE',
                'IDENTITY_PROOF',
                'VEHICLE_REGISTRATION',
                'VEHICLE_INSURANCE',
                'VEHICLE_PHOTO'
            )
        ),

    CONSTRAINT chk_document_verification_status
        CHECK (
            verification_status IN (
                'PENDING',
                'VERIFIED',
                'REJECTED'
            )
        ),

    CONSTRAINT chk_document_file_size
        CHECK (file_size > 0)
);

CREATE INDEX idx_application_documents_application_id
    ON driver_application_documents(application_id);

CREATE INDEX idx_application_documents_type
    ON driver_application_documents(document_type);

CREATE INDEX idx_application_documents_status
    ON driver_application_documents(verification_status);

CREATE INDEX idx_application_documents_uploaded_at
    ON driver_application_documents(uploaded_at);
