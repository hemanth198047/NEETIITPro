package app.neetiitpro.security;

/** Email delivery seam. Only a development implementation exists: it records the message and delivers nothing. Real delivery needs a provider and credentials (a release dependency). */
public interface EmailProvider {
  String name();
  boolean real();
  void send(String to, String subject, String body) throws Exception;
}
