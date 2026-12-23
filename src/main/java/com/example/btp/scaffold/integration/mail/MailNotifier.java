package com.example.btp.scaffold.integration.mail;

public interface MailNotifier {

    void send(String recipient, String subject, String body);
}
