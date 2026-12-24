package app.neetiitpro.billing;

/** Payment seam: the sandbox (no money moves) and a Razorpay Payment Links adapter (tested only against a fake server; needs the business's account, keys and authorisation). */
public interface PaymentProvider {
  record Session(String providerRef, String url) {}
  String name();
  boolean real();
  Session createCheckout(String orderId, int amountMinor, String currency) throws Exception;
  /** providerRef is the provider's payment reference recorded when the payment was confirmed; refundId lets the provider's webhook be matched back. */
  void refund(String providerRef, int amountMinor, String reason, String refundId) throws Exception;
}
