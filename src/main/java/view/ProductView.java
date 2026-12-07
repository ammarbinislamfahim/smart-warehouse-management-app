package view;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Scanner;

import model.Product;
import model.StockMovement;

/**
 * Console view with safe EOF handling and BigDecimal/date input validation.
 */
public class ProductView {
    private final Scanner scanner = new Scanner(System.in);

    public String showMenuAndGetChoice() {
        System.out.print("""

                Warehouse Management System (Console)
                1) Add Product
                2) Remove Product
                3) Search Product
                4) Edit Product Details
                5) Show All Products
                6) Record Stock Movement
                7) Recent Stock Movements
                0) Exit
                Choose: """);
        return readLineOrExit();
    }

    public String prompt(String message) {
        System.out.print(message);
        return readLineOrExit().trim();
    }

    public LocalDate readDate(String message) {
        while (true) {
            try {
                return LocalDate.parse(prompt(message));
            } catch (DateTimeParseException e) {
                showMessage("Invalid date format. Use YYYY-MM-DD.");
            }
        }
    }

    public BigDecimal readPrice(String message) {
        while (true) {
            var text = prompt(message);
            try {
                var value = new BigDecimal(text).setScale(2, RoundingMode.HALF_UP);
                if (value.compareTo(BigDecimal.ZERO) >= 0 && value.compareTo(Product.MAX_PRICE) <= 0) {
                    return value;
                }
                showMessage("Price must be between 0.00 and 99,999,999.99.");
            } catch (NumberFormatException e) {
                showMessage("Invalid decimal price. Example: 12.50");
            }
        }
    }

    public int readQuantity(String message) {
        while (true) {
            var text = prompt(message);
            try {
                int value = Integer.parseInt(text);
                if (value >= 0) {
                    return value;
                }
                showMessage("Quantity cannot be negative.");
            } catch (NumberFormatException e) {
                showMessage("Invalid whole number. Try again.");
            }
        }
    }

    public void showMessage(String message) {
        System.out.println(message);
    }

    public void showProducts(List<Product> products) {
        products.forEach(System.out::println);
    }

    public void showMovements(List<StockMovement> movements) {
        for (var m : movements) {
            System.out.printf("#%d | %s | %s | %s (%d -> %d) | Ref: %s | %s%n",
                    m.id(), m.productId(), m.type().label(), m.formattedDelta(),
                    m.quantityBefore(), m.quantityAfter(),
                    m.referenceNo().isEmpty() ? "-" : m.referenceNo(),
                    m.reason());
        }
    }

    private String readLineOrExit() {
        if (!scanner.hasNextLine()) {
            return "0";
        }
        return scanner.nextLine();
    }
}
