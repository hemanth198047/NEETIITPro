package app.neetiitpro.platform;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * DBT-01: malware scanning of uploads before they are stored. Two adapters: "none" (development default; files are stored
 * as NOT_SCANNED, which the asset lists show) and "clamd" (ClamAV daemon, INSTREAM command over TCP). With clamd configured
 * the check fails closed: a file is refused when the scanner cannot be reached, never stored unscanned.
 * Tested only against a fake clamd on this machine; never against a real ClamAV installation.
 */
public final class UploadScanner {
  private UploadScanner() {}

  public enum Verdict { CLEAN, NOT_SCANNED }

  private static volatile String host = null; // null = no scanner
  private static volatile int port = 3310;
  private static volatile int timeoutMs = 10_000;

  /** Configure from settings: AV_PROVIDER (none|clamd), CLAMD_HOST, CLAMD_PORT. Invalid settings stop start-up. */
  public static void configure(String provider, String clamdHost, String clamdPort) {
    String p = provider == null || provider.isBlank() ? "none" : provider.trim();
    if (p.equals("none")) { host = null; Providers.register("antivirus", "none", false, "Uploads are type-checked and size-limited but NOT scanned for malware"); return; }
    if (!p.equals("clamd")) throw new IllegalStateException("AV_PROVIDER must be none or clamd");
    if (clamdHost == null || clamdHost.isBlank()) throw new IllegalStateException("CLAMD_HOST is required for AV_PROVIDER=clamd");
    int pt;
    try { pt = clamdPort == null || clamdPort.isBlank() ? 3310 : Integer.parseInt(clamdPort.trim()); } catch (NumberFormatException e) { throw new IllegalStateException("CLAMD_PORT must be a number"); }
    if (pt < 1 || pt > 65535) throw new IllegalStateException("CLAMD_PORT must be 1-65535");
    host = clamdHost.trim(); port = pt;
    Providers.register("antivirus", "clamd", true, "ClamAV daemon at " + host + ":" + pt + "; uploads are refused if it cannot be reached");
  }

  /** For tests: point at a fake daemon, or null for none. */
  public static void use(String h, int p, int timeout) { host = h; port = p; timeoutMs = timeout; }

  public static boolean enabled() { return host != null; }

  /**
   * Scans the bytes. Returns CLEAN or NOT_SCANNED (no scanner configured); throws 422 MALWARE_DETECTED for an infected
   * file and 503 SCANNER_UNAVAILABLE when the configured scanner cannot give an answer. Call outside any DB transaction.
   */
  public static Verdict scan(byte[] data) {
    String h = host;
    if (h == null) return Verdict.NOT_SCANNED;
    String reply;
    try (Socket s = new Socket()) {
      s.connect(new InetSocketAddress(h, port), timeoutMs);
      s.setSoTimeout(timeoutMs);
      var out = new DataOutputStream(s.getOutputStream());
      out.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
      for (int off = 0; off < data.length; off += 64 * 1024) {
        int n = Math.min(64 * 1024, data.length - off);
        out.writeInt(n); out.write(data, off, n);
      }
      out.writeInt(0); out.flush();
      reply = readReply(s.getInputStream());
    } catch (Exception e) {
      Providers.failure("antivirus", e.getClass().getSimpleName());
      throw new ApiException(503, "SCANNER_UNAVAILABLE", "The upload could not be checked for malware right now, so it was not stored. Please try again in a few minutes.");
    }
    return interpret(reply);
  }

  /** clamd replies "stream: OK", "stream: <name> FOUND" or "... ERROR". Anything else is treated as unavailable. */
  static Verdict interpret(String reply) {
    String r = reply == null ? "" : reply.trim();
    if (r.endsWith(" OK")) { Providers.success("antivirus"); return Verdict.CLEAN; }
    if (r.endsWith(" FOUND")) {
      Log.warn("upload.malware_refused", "signature", r.replaceFirst("^stream: ", "").replaceFirst(" FOUND$", ""));
      throw new ApiException(422, "MALWARE_DETECTED", "This file was refused because the malware scanner flagged it. If you think this is wrong, contact your institute.");
    }
    Providers.failure("antivirus", r.length() > 120 ? r.substring(0, 120) : r);
    throw new ApiException(503, "SCANNER_UNAVAILABLE", "The upload could not be checked for malware right now, so it was not stored. Please try again in a few minutes.");
  }

  private static String readReply(InputStream in) throws Exception {
    ByteArrayOutputStream b = new ByteArrayOutputStream();
    int ch;
    while ((ch = in.read()) != -1 && ch != 0 && b.size() < 1024) b.write(ch);
    return b.toString(StandardCharsets.US_ASCII);
  }
}
