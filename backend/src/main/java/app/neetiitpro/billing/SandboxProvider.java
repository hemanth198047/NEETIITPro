package app.neetiitpro.billing;

/** Pretend provider for development. It charges nothing and moves no money; payment outcomes come from a development control that sends signed webhooks, exactly as a real provider would. */
public final class SandboxProvider implements PaymentProvider {
  @Override public String name() { return "sandbox"; }
  @Override public boolean real() { return false; }
  @Override public Session createCheckout(String orderId, int amountMinor, String currency) { return new Session("sbx_" + orderId, "/billing/sandbox/" + orderId); }
  @Override public void refund(String providerRef, int amountMinor, String reason, String refundId) { /* nothing to reverse: no money ever moved */ }
}
