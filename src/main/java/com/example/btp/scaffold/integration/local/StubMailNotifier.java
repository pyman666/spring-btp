package com.example.btp.scaffold.integration.local;

import com.example.btp.scaffold.integration.mail.MailNotifier;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Slf4j
public class StubMailNotifier implements MailNotifier {

    private final List<SentMail> sent = new CopyOnWriteArrayList<>();

    @Override
    public void send(String recipient, String subject, String body) {
        sent.add(new SentMail(recipient, subject, body));
        log.info("[local email] to={} subject={}", recipient, subject);
    }

    public List<SentMail> sentMails() {
        return List.copyOf(sent);
    }

    public record SentMail(String recipient, String subject, String body) {
    }
}
