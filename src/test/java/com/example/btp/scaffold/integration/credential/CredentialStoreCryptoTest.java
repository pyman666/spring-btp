package com.example.btp.scaffold.integration.credential;

import com.nimbusds.jose.EncryptionMethod;
import com.nimbusds.jose.JWEAlgorithm;
import com.nimbusds.jose.JWEHeader;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.RSAEncrypter;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class CredentialStoreCryptoTest {

    @Test
    void signsClientAssertionWithBindingPrivateKey() throws Exception {
        KeyPair keyPair = rsaKeyPair();

        String assertion = CredentialStoreCrypto.clientAssertion("client-id",
                "https://auth.example.com/oauth/token", pkcs8(keyPair));

        SignedJWT jwt = SignedJWT.parse(assertion);
        assertThat(jwt.verify(new RSASSAVerifier((RSAPublicKey) keyPair.getPublic()))).isTrue();
        assertThat(jwt.getJWTClaimsSet().getIssuer()).isEqualTo("client-id");
        assertThat(jwt.getJWTClaimsSet().getAudience())
                .containsExactly("https://auth.example.com/oauth/token");
        assertThat(jwt.getJWTClaimsSet().getJWTID()).isNotBlank();
    }

    @Test
    void decryptsCredentialStoreJwePayload() throws Exception {
        KeyPair keyPair = rsaKeyPair();
        JWEObject jwe = new JWEObject(
                new JWEHeader(JWEAlgorithm.RSA_OAEP_256, EncryptionMethod.A256GCM),
                new Payload("{\"clientId\":\"graph-client\"}"));
        jwe.encrypt(new RSAEncrypter((RSAPublicKey) keyPair.getPublic()));

        assertThat(CredentialStoreCrypto.decrypt(jwe.serialize(), pkcs8(keyPair)))
                .isEqualTo("{\"clientId\":\"graph-client\"}");
    }

    private static KeyPair rsaKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private static String pkcs8(KeyPair keyPair) {
        return Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded());
    }
}
