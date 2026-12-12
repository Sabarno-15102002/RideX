package com.ridex.location.dto;

import java.security.Principal;
import java.util.UUID;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class AuthenticatedUser implements Principal {

    private UUID userId;

    private String role;

    @Override
    public String getName() {
        return userId.toString();
    }
}