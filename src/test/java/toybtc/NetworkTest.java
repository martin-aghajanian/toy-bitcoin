package toybtc;

import org.junit.jupiter.api.Test;
import java.net.URI;
import java.net.http.*;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.regex.*;
import static org.junit.jupiter.api.Assertions.*;

/** Starts 3 real nodes on local ports, sends a multi-input/multi-output tx and mines on node 1, checks all converge. */
class NetworkTest {
    final HttpClient http = HttpClient.newHttpClient();

    String call(int port, String path, String body) {
        try {
            var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
            return http.send(body == null ? b.build() : b.POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString()).body();
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    long balance(int port) {
        Matcher m = Pattern.compile("\"balance\":(\\d+)").matcher(call(port, "/api/state", null));
        assertTrue(m.find());
        return Long.parseLong(m.group(1));
    }

    static void waitUntil(BooleanSupplier cond) throws InterruptedException {
        for (long end = System.currentTimeMillis() + 60_000; !cond.getAsBoolean(); Thread.sleep(100))
            assertTrue(System.currentTimeMillis() < end, "timed out");
    }

    boolean sameChain(int blocks) {
        String c = call(18001, "/chain", null);
        return c.split("\n\n").length == blocks && c.equals(call(18002, "/chain", null)) && c.equals(call(18003, "/chain", null));
    }

    @Test void threeNodesAgreeAfterSendAndMine() throws Exception {
        Node n1 = new Node(18001, List.of(18002, 18003)), n2 = new Node(18002, List.of(18001, 18003)), n3 = new Node(18003, List.of(18001, 18002));
        List<Node> nodes = List.of(n1, n2, n3);
        for (Node n : nodes) n.start();
        try {
            assertTrue(call(18001, "/api/mine", "").startsWith("ok"));
            assertTrue(call(18001, "/api/mine", "").startsWith("ok"));
            waitUntil(() -> sameChain(3)); // genesis + 2 blocks, node 1 owns two 50 BTC outputs

            String r = call(18001, "/api/send", n2.wallet.address + " 7000000000\n" + n3.wallet.address + " 500000000");
            assertTrue(r.startsWith("ok"), r);
            String txid = r.substring(3);
            waitUntil(() -> call(18002, "/api/state", null).contains(txid) && call(18003, "/api/state", null).contains(txid));

            assertTrue(call(18001, "/api/mine", "").startsWith("ok"));
            waitUntil(() -> sameChain(4));
            assertEquals(7_500_000_000L, balance(18001)); // 150 - 75
            assertEquals(7_000_000_000L, balance(18002));
            assertEquals(500_000_000L, balance(18003));
        } finally {
            nodes.forEach(Node::stop);
        }
    }
}
