package trading;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.rabbitmq.client.BuiltinExchangeType;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.DeliverCallback;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public class Exchange {
    private static final int DEPTH_LEVELS = 5;

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(args[0]);

        ConnectionFactory factory = new ConnectionFactory();
        factory.setHost("localhost");
        factory.setPort(port);

        Connection conn = factory.newConnection();
        Channel channel = conn.createChannel();
        Channel bookChannel = conn.createChannel();

        channel.queueDeclare("orders", true, false, false, null);
        channel.exchangeDeclare("trades", BuiltinExchangeType.FANOUT, true);
        bookChannel.exchangeDeclare("book", BuiltinExchangeType.FANOUT, true);

        Gson gson = new Gson();
        Map<String, OrderBook> books = new ConcurrentHashMap<>();

        // FR2: every trade is also saved to trades.csv and survives a restart.
        TradeHistory history = new TradeHistory(Path.of("trades.csv"));
        System.out.println("Loaded " + history.all().size()
                + " past trades from trades.csv");

        Consumer<Trade> publish = trade -> {
            history.record(trade);
            try {
                channel.basicPublish(
                        "trades",
                        "",
                        null,
                        gson.toJson(trade).getBytes(StandardCharsets.UTF_8)
                );
            } catch (IOException e) {
                System.out.println("Could not publish trade: " + e.getMessage());
            }
        };

        // FR1: open orders are saved to orderbook.csv and restored at start-up.
        Persistence store = new Persistence(Path.of("."));
        List<Order> saved = store.loadOrders();
        Map<String, List<Order>> bySymbol = new HashMap<>();

        for (Order o : saved) {
            bySymbol.computeIfAbsent(
                    o.symbol(), s -> new ArrayList<>()
            ).add(o);
        }

        for (Map.Entry<String, List<Order>> e : bySymbol.entrySet()) {
            books.computeIfAbsent(
                    e.getKey(), s -> new OrderBook(publish)
            ).restore(e.getValue());
        }

        System.out.println("Restored " + saved.size()
                + " open orders from orderbook.csv");

        // FR6: publish order-book depth regularly to the price board.
        ScheduledExecutorService timer =
                Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread t = new Thread(r, "book-publisher");
                    t.setDaemon(true);
                    return t;
                });

        timer.scheduleAtFixedRate(() -> {
            try {
                for (OrderBook b : books.values()) {
                    publishBook(bookChannel, gson, b);
                }
            } catch (Exception e) {
                System.out.println("Could not publish book: " + e.getMessage());
            }
        }, 1, 2, TimeUnit.SECONDS);

        // Validate incoming messages and safely reject malformed orders.
        DeliverCallback onOrder = (tag, delivery) -> {
            String message = new String(
                    delivery.getBody(), StandardCharsets.UTF_8
            );

            long deliveryTag =
                    delivery.getEnvelope().getDeliveryTag();

            Order order;

            try {
                order = gson.fromJson(message, Order.class);
            } catch (JsonParseException e) {
                System.out.println(
                        "REJECTED malformed JSON: " + e.getMessage()
                );
                channel.basicReject(deliveryTag, false);
                return;
            }

            // Reject invalid orders without requeuing them.
            if (!isValid(order)) {
                System.out.println("REJECTED invalid order: " + message);
                channel.basicReject(deliveryTag, false);
                return;
            }

            OrderBook book = books.computeIfAbsent(
                    order.symbol(), s -> new OrderBook(publish)
            );

            book.handle(order);
            saveAll(store, books);
            publishBook(bookChannel, gson, book);

            channel.basicAck(deliveryTag, false);
        };

        channel.basicConsume("orders", false, onOrder, tag -> {});
        System.out.println("Exchange waiting for orders...");
    }

    // Validate order information before processing.
    static boolean isValid(Order o) {
        if (o == null
                || o.user() == null
                || o.symbol() == null
                || o.side() == null) {
            return false;
        }

        // Reject empty usernames and stock symbols.
        if (o.user().isBlank() || o.symbol().isBlank()) {
            return false;
        }

        // Only BUY and SELL orders are accepted.
        if (!o.side().equals("BUY") && !o.side().equals("SELL")) {
            return false;
        }

        // Order quantity must be positive.
        if (o.qty() <= 0) {
            return false;
        }

        // Market orders do not require a limit price.
        if (o.isMarket()) {
            return true;
        }

        // Limit orders require a finite and positive price.
        return Double.isFinite(o.price()) && o.price() > 0;
    }

    private static void saveAll(
            Persistence store, Map<String, OrderBook> books) {

        List<Order> all = new ArrayList<>();

        for (OrderBook b : books.values()) {
            all.addAll(b.openOrders());
        }

        try {
            store.saveOrders(all);
        } catch (IOException e) {
            System.out.println(
                    "Could not save order book: " + e.getMessage()
            );
        }
    }

    private static void publishBook(
            Channel bookChannel, Gson gson, OrderBook book)
            throws IOException {

        byte[] body = gson.toJson(
                book.depth(DEPTH_LEVELS)
        ).getBytes(StandardCharsets.UTF_8);

        synchronized (bookChannel) {
            bookChannel.basicPublish("book", "", null, body);
        }
    }
}
