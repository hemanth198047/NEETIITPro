package app.neetiitpro.billing;

/** Payment seam. A real provider (for example Razorpay, Stripe, Cashfree) needs an account, keys, tax and legal set-up and is NOT implemented. Only a sandbox exists. */
public interface PaymentProvider {
  record Session(String providerRef, String url) {}
  String name();
  boolean real();
  Session createCheckout(String orderId, int amountMinor, String currency) throws Exception;
  void refund(String providerRef, int amountMinor, String reason) throws Exception;
}
