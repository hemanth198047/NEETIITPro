package app.neetiitpro.platform;

public class ApiException extends RuntimeException {
  public final int status;
  public final String code;
  public ApiException(int status, String code, String message) { super(message); this.status = status; this.code = code; }
  public static ApiException badRequest(String m) { return new ApiException(400, "BAD_REQUEST", m); }
  public static ApiException unauthorized() { return new ApiException(401, "UNAUTHENTICATED", "Sign in required"); }
  public static ApiException forbidden(String m) { return new ApiException(403, "FORBIDDEN", m); }
  /** Used for objects outside the caller's tenant/ownership: do not reveal existence. */
  public static ApiException notFound(String what) { return new ApiException(404, "NOT_FOUND", what + " not found"); }
  public static ApiException conflict(String code, String m) { return new ApiException(409, code, m); }
}
