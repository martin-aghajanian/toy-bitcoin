package toybtc;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.*;
import java.util.function.BiFunction;
import java.util.stream.IntStream;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.stream.Collectors.joining;

/** A full node: chain + wallet + HTTP server (UI, UI API, gossip). Usage: java -jar node.jar PORT [PEER,PEER,...] */
public final class Node {
    final int port;
    final List<Integer> peers;
    final Chain chain = new Chain();
    final Wallet wallet = new Wallet();
    final Set<String> seen = new HashSet<>(); // tx ids and block hashes already accepted; stops gossip loops
    final HttpClient http = HttpClient.newHttpClient();
    HttpServer server;

    Node(int port, List<Integer> peers) { this.port = port; this.peers = peers; }

    public static void main(String[] args) throws IOException {
        List<Integer> peers = args.length > 1 ? Arrays.stream(args[1].split(",")).map(Integer::parseInt).toList() : List.of();
        new Node(Integer.parseInt(args[0]), peers).start();
        System.out.println("Satoshi's Ledger node on http://localhost:" + args[0] + "  peers: " + peers);
    }

    void start() throws IOException {
        String index = new String(Node.class.getResourceAsStream("/index.html").readAllBytes(), UTF_8);
        // No executor is set, so all requests run one at a time on the server thread: the chain needs no locks.
        server = HttpServer.create(new InetSocketAddress(port), 0);
        route("/", "text/html", (q, body) -> index);
        route("/api/state", "application/json", (q, body) -> state());
        route("/api/send", "text/plain", (q, body) -> send(body));
        route("/api/mine", "text/plain", (q, body) -> mine());
        route("/gossip/tx", "text/plain", (q, body) -> receiveTx(Tx.decode(body)));
        route("/gossip/block", "text/plain", (q, body) -> receiveBlock(Block.decode(body), Integer.parseInt(q.substring(5))));
        route("/chain", "text/plain", (q, body) -> Block.encodeChain(chain.blocks));
        server.start();
    }

    void stop() { server.stop(0); }

    private void route(String path, String type, BiFunction<String, String, String> handler) {
        server.createContext(path, ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), UTF_8), res;
            int code = 200;
            try { res = handler.apply(ex.getRequestURI().getQuery(), body); }
            catch (RuntimeException e) { res = "error: " + e.getMessage(); code = 400; }
            byte[] out = res.getBytes(UTF_8);
            ex.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
            ex.sendResponseHeaders(code, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
    }

    /** Accept a tx from the UI or a peer; if it is new and valid, forward it to all peers. */
    String receiveTx(Tx tx) {
        String id = tx.id();
        if (seen.contains(id)) return "already seen";
        String err = chain.addTx(tx);
        if (err != null) return "rejected: " + err;
        seen.add(id);
        broadcast("/gossip/tx", tx.encode(true));
        return "ok " + id;
    }

    /** Accept a block (from = sender port, 0 if mined here); if it is new and valid, forward it to all peers. */
    String receiveBlock(Block b, int from) {
        String hash = b.hash();
        if (seen.contains(hash)) return "already seen";
        String err = chain.addBlock(b);
        if (err != null && from != 0 && !b.prevHash().equals(chain.tip().hash())) // fork, or we are behind
            err = chain.replace(Block.decodeChain(get(from, "/chain"))) ? null : "not part of a longer valid chain";
        if (err != null) return "rejected: " + err;
        seen.add(hash);
        broadcast("/gossip/block?from=" + port, b.encode());
        return "ok " + hash;
    }

    /** UI send form: body has one "address amountInSats" line per output. */
    String send(String body) {
        List<Tx.Out> outs = body.lines().filter(l -> !l.isBlank()).map(l -> l.trim().split("\\s+"))
            .map(p -> new Tx.Out(Long.parseLong(p[1]), p[0])).toList();
        return receiveTx(wallet.createTx(chain.poolUtxo, outs));
    }

    /** Coinbase + all mempool txs, then mine on this thread until PoW is met, then gossip the block. */
    String mine() {
        List<Tx> txs = new ArrayList<>();
        txs.add(new Tx(chain.blocks.size(), List.of(), List.of(new Tx.Out(Chain.REWARD, wallet.address))));
        txs.addAll(chain.mempool.values());
        long start = System.currentTimeMillis();
        Block b = Block.mine(chain.tip().hash(), txs);
        return receiveBlock(b, 0) + " nonce=" + b.nonce() + " time=" + (System.currentTimeMillis() - start) + "ms";
    }

    void broadcast(String path, String body) {
        for (int p : peers) http.sendAsync(request(p, path).POST(HttpRequest.BodyPublishers.ofString(body)).build(), BodyHandlers.discarding());
    }

    String get(int peer, String path) {
        try { return http.send(request(peer, path).build(), BodyHandlers.ofString()).body(); }
        catch (IOException | InterruptedException e) { throw new RuntimeException("peer " + peer + " unreachable"); }
    }

    private static HttpRequest.Builder request(int peer, String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + peer + path)).timeout(Duration.ofSeconds(20));
    }

    // ---- hand-built JSON for the UI (all values are numbers or hex strings, so no escaping is needed) ----

    String state() {
        List<Block> bl = chain.blocks;
        return "{\"port\":" + port + ",\"peers\":" + peers + ",\"address\":\"" + wallet.address + "\",\"balance\":"
            + chain.balance(wallet.address) + ",\"difficulty\":" + Block.DIFFICULTY + ",\"mempool\":["
            + chain.mempool.values().stream().map(Node::json).collect(joining(",")) + "],\"chain\":["
            + IntStream.range(0, bl.size()).mapToObj(i -> "{\"height\":" + i + ",\"hash\":\"" + bl.get(i).hash()
                + "\",\"prev\":\"" + bl.get(i).prevHash() + "\",\"time\":" + bl.get(i).timestamp() + ",\"nonce\":"
                + bl.get(i).nonce() + ",\"txs\":[" + bl.get(i).txs().stream().map(Node::json).collect(joining(",")) + "]}")
                .collect(joining(",")) + "]}";
    }

    static String json(Tx t) {
        return "{\"id\":\"" + t.id() + "\",\"ins\":[" + t.ins().stream().map(i -> "{\"prev\":\"" + i.prev() + "\",\"idx\":"
            + i.idx() + ",\"from\":\"" + Wallet.addressOf(i.pub()) + "\"}").collect(joining(",")) + "],\"outs\":["
            + t.outs().stream().map(o -> "{\"amount\":" + o.amount() + ",\"addr\":\"" + o.addr() + "\"}").collect(joining(","))
            + "]}";
    }
}
