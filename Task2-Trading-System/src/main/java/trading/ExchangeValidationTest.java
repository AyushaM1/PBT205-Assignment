package trading;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class ExchangeValidationTest {

    @Test
    void acceptsValidLimitOrder() {
        Order order = new Order("buyer", "BUY", "XYZ", 100, 10.0);
        assertTrue(Exchange.isValid(order));
    }

    @Test
    void acceptsValidMarketOrder() {
        Order order = Order.market("buyer", "BUY", "XYZ", 100);
        assertTrue(Exchange.isValid(order));
    }

    @Test
    void rejectsNullOrder() {
        assertFalse(Exchange.isValid(null));
    }

    @Test
    void rejectsEmptyUsername() {
        Order order = new Order("", "BUY", "XYZ", 100, 10.0);
        assertFalse(Exchange.isValid(order));
    }

    @Test
    void rejectsEmptyStockSymbol() {
        Order order = new Order("buyer", "BUY", "", 100, 10.0);
        assertFalse(Exchange.isValid(order));
    }

    @Test
    void rejectsInvalidOrderSide() {
        Order order = new Order("buyer", "INVALID", "XYZ", 100, 10.0);
        assertFalse(Exchange.isValid(order));
    }

    @Test
    void rejectsZeroQuantity() {
        Order order = new Order("buyer", "BUY", "XYZ", 0, 10.0);
        assertFalse(Exchange.isValid(order));
    }

    @Test
    void rejectsNegativeQuantity() {
        Order order = new Order("buyer", "BUY", "XYZ", -100, 10.0);
        assertFalse(Exchange.isValid(order));
    }

    @Test
    void rejectsNegativeLimitPrice() {
        Order order = new Order("buyer", "BUY", "XYZ", 100, -10.0);
        assertFalse(Exchange.isValid(order));
    }

    @Test
    void rejectsInfiniteLimitPrice() {
        Order order = new Order(
                "buyer", "BUY", "XYZ", 100, Double.POSITIVE_INFINITY
        );
        assertFalse(Exchange.isValid(order));
    }

    @Test
    void rejectsNaNLimitPrice() {
        Order order = new Order(
                "buyer", "BUY", "XYZ", 100, Double.NaN
        );
        assertFalse(Exchange.isValid(order));
    }
}
