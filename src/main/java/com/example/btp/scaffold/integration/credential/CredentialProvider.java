package com.example.btp.scaffold.integration.credential;

import java.util.Map;

public interface CredentialProvider {

    /** Returns the decoded credential payload stored under {@code name}. */
    Map<String, Object> getCredential(String name);
}
