package app.neetiitpro.security;

/** Email delivery seam: a development implementation that records the message and delivers nothing, and an SMTP one (SmtpEmailProvider) that needs the business's mail account and credentials. */
public interface EmailProvider {
  String name();
  boolean real();
  void send(String to, String subject, String body) throws Exception;
}
