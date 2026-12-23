package com.example.btp.scaffold.integration.credential;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.RSADecrypter;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.text.ParseException;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

/**
 * Credential Store cryptography: builds the JWT client assertion used to obtain an access token
 * and decrypts the JWE-wrapped credential payload with the binding's private key.
 */
final class CredentialStoreCrypto {

    private CredentialStoreCrypto() {
    }

    static String clientAssertion(String clientId, String tokenUrl, String pkcs8PrivateKey) {
        try {
            SignedJWT assertion = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256),
                    new JWTClaimsSet.Builder()
                            .issuer(clientId)
                            .audience(tokenUrl)
                            .issueTime(new Date())
                            .jwtID(UUID.randomUUID().toString())
                            .build());
            assertion.sign(new RSASSASigner(privateKey(pkcs8PrivateKey)));
            return assertion.serialize();
        } catch (JOSEException e) {
            throw new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                    "Unable to sign the Credential Store client assertion", e);
        }
    }

    static String decrypt(String compactJwe, String pkcs8PrivateKey) {
        try {
            JWEObject jwe = JWEObject.parse(compactJwe);
            jwe.decrypt(new RSADecrypter(privateKey(pkcs8PrivateKey)));
            Payload payload = jwe.getPayload();
            return payload == null ? "" : payload.toString();
        } catch (ParseException | JOSEException e) {
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Unable to decrypt the Credential Store response", e);
        }
    }

    private static RSAPrivateKey privateKey(String pkcs8Base64) {
        try {
            byte[] keyBytes = Base64.getMimeDecoder().decode(pkcs8Base64);
            return (RSAPrivateKey) KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                    "Credential Store binding contains an invalid private key", e);
        }
    }
}
