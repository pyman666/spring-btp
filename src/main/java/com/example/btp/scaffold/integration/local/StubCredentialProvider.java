package com.example.btp.scaffold.integration.local;

import com.example.btp.scaffold.integration.credential.CredentialProvider;

import java.util.Map;

public class StubCredentialProvider implements CredentialProvider {

    @Override
    public Map<String, Object> getCredential(String name) {
        return Map.of(
                "clientId", "local-client-id",
                "clientSecret", "local-client-secret",
                "tenantId", "local-tenant",
                "sender", "no-reply@example.local");
    }
}
