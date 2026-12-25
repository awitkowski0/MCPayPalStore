package bond.thematic.paypalstore.paypal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bond.thematic.paypalstore.config.StoreConfig;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** What is sent to PayPal, checked against a stand-in on this machine. Nothing reaches the real one. */
class PayPalServiceTest {
    private static HttpServer server;
    private static final Map<String, JsonObject> received = new ConcurrentHashMap<>();
    private static final Map<String, String> replies = new ConcurrentHashMap<>();

    @BeforeAll
    static void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (body.startsWith("{")) {
                received.put(path, JsonParser.parseString(body).getAsJsonObject());
            }
            String reply = path.equals("/v1/oauth2/token") ? "{\"access_token\":\"t\",\"expires_in\":3600}"
                    : replies.getOrDefault(path, "{\"id\":\"X-1\"}");
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        System.setProperty("paypalstore.apiBase", "http://127.0.0.1:" + server.getAddress().getPort());
        StoreConfig.ConfigData config = new StoreConfig.ConfigData();
        config.clientId = "test-id";
        config.clientSecret = "test-secret";
        StoreConfig.use(config);
    }

    @AfterAll
    static void stop() {
        server.stop(0);
        System.clearProperty("paypalstore.apiBase");
    }

    /** A subscription written without an interval. */
    private static StoreConfig.StoreItem vip() {
        StoreConfig.StoreItem item = new StoreConfig.StoreItem("vip", "&6VIP &7(Monthly)", 15, "USD", List.of(), "",
                "", List.of(), null, null, "", "", 0);
        item.isSubscription = true;
        item.interval = null;
        return item;
    }

    @Test
    void aPlanAlwaysHasAPeriod() {
        PayPalService.createPlan(vip(), "PROD-1").join();
        JsonObject plan = received.get("/v1/billing/plans");
        JsonObject cycle = plan.getAsJsonArray("billing_cycles").get(0).getAsJsonObject();
        assertEquals("MONTH", cycle.getAsJsonObject("frequency").get("interval_unit").getAsString());
        assertEquals(1, cycle.getAsJsonObject("frequency").get("interval_count").getAsInt());
        assertEquals("15.00", cycle.getAsJsonObject("pricing_scheme").getAsJsonObject("fixed_price").get("value").getAsString());
        assertEquals("Recurring subscription for VIP (Monthly)", plan.get("description").getAsString());
    }

    @Test
    void anIntroIsChargedOnceBeforeTheNormalPrice() {
        StoreConfig.StoreItem item = vip();
        item.intro = new bond.thematic.paypalstore.billing.Intro();
        item.intro.price = 30;
        item.intro.intervalCount = 3;
        PayPalService.createPlan(item, "PROD-1").join();
        var cycles = received.get("/v1/billing/plans").getAsJsonArray("billing_cycles");
        assertEquals(2, cycles.size());
        JsonObject first = cycles.get(0).getAsJsonObject();
        assertEquals("TRIAL", first.get("tenure_type").getAsString());
        assertEquals(1, first.get("sequence").getAsInt());
        assertEquals(1, first.get("total_cycles").getAsInt());
        assertEquals(3, first.getAsJsonObject("frequency").get("interval_count").getAsInt());
        assertEquals("30.00", first.getAsJsonObject("pricing_scheme").getAsJsonObject("fixed_price").get("value").getAsString());
        JsonObject then = cycles.get(1).getAsJsonObject();
        assertEquals("REGULAR", then.get("tenure_type").getAsString());
        assertEquals(2, then.get("sequence").getAsInt());
        assertEquals(0, then.get("total_cycles").getAsInt());
        assertEquals(1, then.getAsJsonObject("frequency").get("interval_count").getAsInt());
        assertEquals("15.00", then.getAsJsonObject("pricing_scheme").getAsJsonObject("fixed_price").get("value").getAsString());
    }

    @Test
    void anOrderChargesTheSalePrice() {
        StoreConfig.StoreItem rank = vip();
        rank.isSubscription = false;
        StoreConfig.get().sales.add(bond.thematic.paypalstore.sale.Sale.lasting("Sale", 25, System.currentTimeMillis(), 60_000,
                List.of()));
        PayPalService.createOrder(rank, StoreConfig.price(rank).amount(), "player").join();
        assertEquals(15, StoreConfig.price(vip()).amount(), "a subscription's price is set at PayPal");
        StoreConfig.get().sales.clear();
        JsonObject unit = received.get("/v2/checkout/orders").getAsJsonArray("purchase_units").get(0).getAsJsonObject();
        assertEquals("11.25", unit.getAsJsonObject("amount").get("value").getAsString());
        assertEquals("11.25", unit.getAsJsonObject("amount").getAsJsonObject("breakdown").getAsJsonObject("item_total")
                .get("value").getAsString());
    }

    @Test
    void aSubscriptionNeedsALink() {
        replies.put("/v1/billing/subscriptions",
                "{\"id\":\"I-1\",\"links\":[{\"rel\":\"approve\",\"href\":\"https://pay\"}]}");
        assertEquals("https://pay", PayPalService.createSubscription(vip(), "P-1", "uuid").join().approveLink);
        replies.put("/v1/billing/subscriptions", "{\"name\":\"INVALID_REQUEST\"}");
        CompletionException refused = assertThrows(CompletionException.class,
                () -> PayPalService.createSubscription(vip(), "P-1", "uuid").join());
        assertTrue(refused.getMessage().contains("INVALID_REQUEST"));
    }

    @Test
    void theNextPaymentIsRead() {
        replies.put("/v1/billing/subscriptions/I-1", "{\"status\":\"ACTIVE\",\"billing_info\":{\"next_billing_time\":"
                + "\"2027-01-25T10:00:00Z\",\"last_payment\":{\"time\":\"2026-12-25T10:00:00Z\"}}}");
        PayPalService.SubscriptionDetails details = PayPalService.getSubscriptionDetails("I-1").join();
        assertEquals("ACTIVE", details.status);
        assertEquals("2026-12-25T10:00:00Z", details.lastPaymentTime);
        assertEquals("2027-01-25T10:00:00Z", details.nextBillingTime);
        replies.put("/v1/billing/subscriptions/I-2", "{\"status\":\"CANCELLED\"}");
        assertEquals("CANCELLED", PayPalService.getSubscriptionDetails("I-2").join().status);
    }
}
