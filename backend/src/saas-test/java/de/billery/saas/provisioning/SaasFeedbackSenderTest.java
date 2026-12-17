package de.billery.saas.provisioning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Configuration stays server-side and must name a single topic on a secure connection. */
class SaasFeedbackSenderTest {
  @Test
  void disabledWithoutASafeDestination() {
    for (String url :
        List.of(
            "",
            "invalid url",
            "http://example.org/topic",
            "http://localhost:80@example.org/topic",
            "https://example.org/",
            "https://example.org/topic?email=other",
            "https://example.org/topic#fragment")) {
      assertFalse(new SaasFeedbackSender(url, "").enabled(), url);
    }
    assertFalse(new SaasFeedbackSender("https://example.org/private", "bad\ntoken").enabled());
    assertFalse(new SaasFeedbackSender("https://example.org/private", "").enabled());
    assertTrue(new SaasFeedbackSender("https://example.org/private", "tk_publish").enabled());
  }

  @Test
  void connectionFailureIsDistinctFromRefusal() throws IOException {
    int port;
    // Bind loopback only, then release the port to make the client observe a connection refusal.
    // nosemgrep: java.lang.security.audit.crypto.unencrypted-socket.unencrypted-socket
    try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      port = socket.getLocalPort();
    }
    SaasFeedbackSender sender =
        new SaasFeedbackSender("http://localhost:" + port + "/test", "tk_publish");
    assertEquals(SaasFeedback.Outcome.UNAVAILABLE, sender.publish("test"));
  }
}
