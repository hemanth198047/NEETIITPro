package app.neetiitpro.security;

import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Log;
import app.neetiitpro.platform.Providers;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.UUID;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Plain SMTP client for any provider that offers SMTP submission (for example Amazon SES, SendGrid, Zoho, a company mail server).
 * TLS: "starttls" (port 587, the default and required outside development) or "implicit" (port 465); "none" only for local tests.
 * AUTH PLAIN over TLS. The message is UTF-8 text, base64-encoded. A row is kept in email_outbox with status SENT or FAILED but WITHOUT
 * the body (reset links are secrets). TESTED ONLY AGAINST A LOCAL FAKE SERVER (SmtpEmailProviderTest).
 */
public final class SmtpEmailProvider implements EmailProvider {
  private final Db db; private final String host, user, pass, from, tls; private final int port;
  public SmtpEmailProvider(Db db, String host, int port, String user, String pass, String from, String tls) {
    if (host == null || host.isBlank() || from == null || !from.contains("@")) throw new IllegalStateException("SMTP_HOST and EMAIL_FROM are required for EMAIL_PROVIDER=smtp");
    if (!tls.matches("starttls|implicit|none")) throw new IllegalStateException("SMTP_TLS must be starttls, implicit or none");
    if (tls.equals("none") && user != null && !user.isBlank() && !"localhost".equals(host) && !"127.0.0.1".equals(host))
      throw new IllegalStateException("Refusing to send a password without TLS: SMTP_TLS=none is only for a mail server on this machine");
    this.db = db; this.host = host; this.port = port; this.user = user; this.pass = pass; this.from = from; this.tls = tls;
  }
  @Override public String name() { return "smtp"; }
  @Override public boolean real() { return true; }

  static String header(String s) { return "=?UTF-8?B?" + Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8)) + "?="; }
  static void check(String to) { if (to == null || !to.matches("[^@\\s<>\"]+@[^@\\s<>\"]+\\.[^@\\s<>\"]+") || to.length() > 254) throw new IllegalArgumentException("Not a valid email address"); }

  @Override public void send(String to, String subject, String body) throws Exception {
    check(to); String status = "SENT";
    try { deliver(to, subject, body); Providers.success("email"); }
    catch (Exception e) { status = "FAILED"; Providers.failure("email", e.getClass().getSimpleName() + ": " + e.getMessage()); Log.warn("email.failed", "error", e.getClass().getSimpleName()); throw e; }
    finally { final String st = status; db.tx((c) -> Db.update(c, "INSERT INTO email_outbox(to_email, subject, body, status) VALUES (?,?,'(not stored)',?)", to, subject, st)); }
  }

  void deliver(String to, String subject, String body) throws Exception {
    Socket s = tls.equals("implicit") ? SSLSocketFactory.getDefault().createSocket() : new Socket();
    s.connect(new InetSocketAddress(host, port), 15000); s.setSoTimeout(30000);
    try {
      var c = new Conv(s); c.expect(220); c.cmd("EHLO neetiitpro", 250);
      if (tls.equals("starttls")) {
        c.cmd("STARTTLS", 220);
        SSLSocket ss = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(s, host, port, true); ss.startHandshake(); s = ss; c = new Conv(s);
        c.cmd("EHLO neetiitpro", 250);
      }
      if (user != null && !user.isBlank()) {
        c.cmd("AUTH PLAIN " + Base64.getEncoder().encodeToString(("\0" + user + "\0" + pass).getBytes(StandardCharsets.UTF_8)), 235);
      }
      c.cmd("MAIL FROM:<" + from + ">", 250); c.cmd("RCPT TO:<" + to + ">", 250, 251); c.cmd("DATA", 354);
      String b64 = Base64.getMimeEncoder(76, "\r\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(body.getBytes(StandardCharsets.UTF_8));
      String msg = "From: NEETIITPro <" + from + ">\r\nTo: <" + to + ">\r\nSubject: " + header(subject) + "\r\nDate: " + ZonedDateTime.now().format(DateTimeFormatter.RFC_1123_DATE_TIME)
          + "\r\nMessage-ID: <" + UUID.randomUUID() + "@neetiitpro>\r\nMIME-Version: 1.0\r\nContent-Type: text/plain; charset=UTF-8\r\nContent-Transfer-Encoding: base64\r\n\r\n" + b64 + "\r\n.";
      c.cmd(msg, 250); c.cmd("QUIT", 221);
    } finally { s.close(); }
  }

  /** One SMTP conversation: sends a line, reads a (possibly multi-line) reply and checks its code. */
  static final class Conv {
    final BufferedReader in; final Writer out;
    Conv(Socket s) throws IOException { in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII)); out = new OutputStreamWriter(s.getOutputStream(), StandardCharsets.US_ASCII); }
    int read() throws IOException { String line; int code; do { line = in.readLine(); if (line == null || line.length() < 3) throw new IOException("SMTP connection closed"); code = Integer.parseInt(line.substring(0, 3)); } while (line.length() > 3 && line.charAt(3) == '-'); return code; }
    void expect(int... ok) throws IOException { int code = read(); for (int k : ok) if (k == code) return; throw new IOException("SMTP server answered " + code); }
    void cmd(String line, int... ok) throws IOException { out.write(line + "\r\n"); out.flush(); expect(ok); }
  }
}
