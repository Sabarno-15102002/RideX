
CREATE TABLE driver_applications (
    id UUID PRIMARY KEY,

    user_id UUID NOT NULL,

    full_name VARCHAR(150) NOT NULL,
    phone_number VARCHAR(20) NOT NULL,

    license_number VARCHAR(50) NOT NULL,

    vehicle_registration_number VARCHAR(30) NOT NULL,
    vehicle_make VARCHAR(100) NOT NULL,
    vehicle_model VARCHAR(100) NOT NULL,
    vehicle_color VARCHAR(50) NOT NULL,
    vehicle_type VARCHAR(30) NOT NULL,

    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',

    rejection_reason VARCHAR(1000),

    reviewed_by UUID,
    reviewed_at TIMESTAMP WITH TIME ZONE,

    submitted_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT uk_driver_applications_user_id
        UNIQUE (user_id),

    CONSTRAINT uk_driver_applications_license_number
        UNIQUE (license_number),

    CONSTRAINT uk_driver_applications_vehicle_registration
        UNIQUE (vehicle_registration_number),

    CONSTRAINT chk_driver_application_status
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),

    CONSTRAINT chk_driver_application_vehicle_type
        CHECK (
            vehicle_type IN (
                'HATCHBACK',
                'SEDAN',
                'SUV',
                'PREMIUM'
            )
        )
);

CREATE INDEX idx_driver_applications_status
    ON driver_applications(status);

CREATE INDEX idx_driver_applications_submitted_at
    ON driver_applications(submitted_at);

CREATE INDEX idx_driver_applications_user_id
    ON driver_applications(user_id);
