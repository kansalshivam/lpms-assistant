package org.egov.assistant.mail;

import java.util.List;
import java.util.Properties;

import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

import org.egov.assistant.chat.ChatService.Line;
import org.egov.assistant.login.Admin;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** "Reach out to us": saves an admin's message and mails it to the team. It never goes to Claude. */
@Component
public class TeamMail {

    private final JdbcTemplate db;
    private final String to;
    private final String from;
    private final String host;
    private final Session session;

    public TeamMail(JdbcTemplate db, @Value("${assistant.mail.to}") String to, @Value("${assistant.mail.from}") String from,
            @Value("${assistant.mail.host}") String host, @Value("${assistant.mail.port}") int port,
            @Value("${assistant.mail.user}") String user, @Value("${assistant.mail.password}") String password,
            @Value("${assistant.mail.starttls}") boolean startTls) {
        this.db = db;
        this.to = to;
        this.from = from;
        this.host = host;
        Properties smtp = new Properties();
        smtp.put("mail.smtp.host", host);
        smtp.put("mail.smtp.port", String.valueOf(port));
        smtp.put("mail.smtp.starttls.enable", String.valueOf(startTls));
        smtp.put("mail.smtp.starttls.required", String.valueOf(startTls));
        smtp.put("mail.smtp.auth", String.valueOf(!user.isBlank()));
        smtp.put("mail.smtp.connectiontimeout", "10000");
        smtp.put("mail.smtp.timeout", "10000");
        smtp.put("mail.smtp.writetimeout", "10000");
        this.session = Session.getInstance(smtp, user.isBlank() ? null : new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(user, password);
            }
        });
    }

    /** Off until the mail settings are filled in. */
    public boolean on() {
        return !to.isBlank() && !from.isBlank() && !host.isBlank();
    }

    public int sentInLastHour(Admin admin) {
        Integer sent = db.queryForObject("select count(*) from team_message where person = ? and created_at > now() - interval '1 hour'",
            Integer.class, admin.id());
        return sent == null ? 0 : sent;
    }

    /** {@code chat}: the chat that led here; empty when the admin wrote from Help directly. */
    public void send(Admin admin, String message, List<Line> chat) throws MessagingException {
        StringBuilder lines = new StringBuilder();
        chat.forEach(line -> lines.append(line.from()).append(": ").append(line.text().replaceAll("\\R\\s*\\R", "\n")).append("\n\n"));
        String conversation = lines.isEmpty() ? null : lines.toString().strip();
        Long id = db.queryForObject("insert into team_message (account, person, reply_to, message, conversation, created_at) "
            + "values (?, ?, ?, ?, ?, now()) returning id", Long.class, admin.account(), admin.id(), admin.email(), message, conversation);

        MimeMessage mail = new MimeMessage(session);
        mail.setFrom(new InternetAddress(from));
        mail.setRecipients(Message.RecipientType.TO, InternetAddress.parse(to));
        if (admin.email() != null) {
            mail.setReplyTo(new InternetAddress[] {new InternetAddress(admin.email())});
        }
        mail.setSubject(subject(admin.account(), message), "UTF-8");
        mail.setText("Account: " + admin.account() + "\n"
            + "Reply to: " + (admin.email() == null ? "(no email on this login)" : admin.email()) + "\n\n"
            + "Message:\n" + message + "\n\n"
            + (conversation == null ? "Sent directly from Help, without a conversation.\n"
                : "Conversation with the assistant:\n" + conversation + "\n"), "UTF-8");
        Transport.send(mail);
        db.update("update team_message set mailed_at = now() where id = ?", id);
    }

    /** "Help request from DEMO: The Go Live button stays…" */
    static String subject(String account, String message) {
        String start = message.strip().replaceAll("\\s+", " ");
        if (start.length() > 60) {
            int cut = start.lastIndexOf(' ', 60);
            start = start.substring(0, cut > 30 ? cut : 60) + "…";
        }
        return "Help request from " + account + ": " + start;
    }
}
