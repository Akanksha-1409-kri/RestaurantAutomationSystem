package com.ras;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@SpringBootApplication
public class RasApplication {
    public static void main(String[] args) { SpringApplication.run(RasApplication.class, args); }
}

@RestController
@RequestMapping("/api")
class RasController {
    private final JdbcTemplate db;
    RasController(JdbcTemplate db) { this.db = db; }

    @GetMapping("/health")
    Map<String,Object> health() { return Map.of("status","ok","application","Restaurant Automation System"); }

    @GetMapping("/dashboard")
    Map<String,Object> dashboard() {
        BigDecimal sales = db.queryForObject(
            "SELECT COALESCE(SUM(total),0) FROM customer_orders WHERE DATE(created_at)=CURDATE()", BigDecimal.class);
        Integer orders = db.queryForObject(
            "SELECT COUNT(*) FROM customer_orders WHERE DATE(created_at)=CURDATE()", Integer.class);
        Integer low = db.queryForObject(
            "SELECT COUNT(*) FROM ingredients WHERE stock < threshold_qty", Integer.class);
        BigDecimal expenses = db.queryForObject(
            "SELECT COALESCE(SUM(amount),0) FROM expenses WHERE expense_date=CURDATE()", BigDecimal.class);
        BigDecimal cash = db.queryForObject("SELECT balance FROM cash_account WHERE id=1", BigDecimal.class);
        return Map.of("todaySales", sales, "todayOrders", orders, "lowStockItems", low,
            "todayExpenses", expenses, "cashBalance", cash);
    }

    @GetMapping("/menu")
    List<Map<String,Object>> menu() {
        return db.queryForList("SELECT id,name,description,price,active FROM menu_items ORDER BY name");
    }

    @PostMapping("/menu")
    ResponseEntity<?> addMenu(@RequestBody Map<String,Object> body) {
        String name = requiredText(body,"name");
        BigDecimal price = decimal(body.get("price"));
        if (price.signum() <= 0) throw new IllegalArgumentException("Price must be greater than zero.");
        db.update("INSERT INTO menu_items(name,description,price) VALUES(?,?,?)",
            name, Objects.toString(body.getOrDefault("description","")), price);
        Long id = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        return ResponseEntity.status(201).body(Map.of("id",id,"message","Menu item added."));
    }

    @GetMapping("/ingredients")
    List<Map<String,Object>> ingredients() {
        return db.queryForList("SELECT id,name,unit,stock,threshold_qty AS thresholdQty,unit_cost AS unitCost, (stock < threshold_qty) AS lowStock FROM ingredients ORDER BY name");
    }

    @PostMapping("/ingredients")
    ResponseEntity<?> addIngredient(@RequestBody Map<String,Object> b) {
        db.update("INSERT INTO ingredients(name,unit,stock,threshold_qty,unit_cost) VALUES(?,?,?,?,?)",
            requiredText(b,"name"), Objects.toString(b.getOrDefault("unit","unit")),
            decimal(b.getOrDefault("stock",0)), decimal(b.getOrDefault("thresholdQty",0)),
            decimal(b.getOrDefault("unitCost",0)));
        return ResponseEntity.status(201).body(Map.of("message","Ingredient added."));
    }

    @PostMapping("/recipes")
    ResponseEntity<?> setRecipe(@RequestBody Map<String,Object> b) {
        long menuId = number(b.get("menuItemId"));
        long ingredientId = number(b.get("ingredientId"));
        BigDecimal qty = decimal(b.get("quantityRequired"));
        if (qty.signum() <= 0) throw new IllegalArgumentException("Recipe quantity must be positive.");
        db.update("INSERT INTO recipes(menu_item_id,ingredient_id,quantity_required) VALUES(?,?,?) " +
            "ON DUPLICATE KEY UPDATE quantity_required=VALUES(quantity_required)", menuId, ingredientId, qty);
        return ResponseEntity.ok(Map.of("message","Recipe saved."));
    }

    @GetMapping("/recipes/{menuId}")
    List<Map<String,Object>> recipe(@PathVariable long menuId) {
        return db.queryForList("SELECT r.ingredient_id AS ingredientId,i.name,i.unit,r.quantity_required AS quantityRequired " +
            "FROM recipes r JOIN ingredients i ON i.id=r.ingredient_id WHERE r.menu_item_id=?", menuId);
    }

    @PostMapping("/orders")
    @Transactional
    ResponseEntity<?> createOrder(@RequestBody Map<String,Object> body) {
        String customer = requiredText(body,"customerName");
        Object rawItems = body.get("items");
        if (!(rawItems instanceof List<?> items) || items.isEmpty())
            throw new IllegalArgumentException("Add at least one menu item to the order.");

        record Line(long menuId, int qty, String name, BigDecimal price) {}
        List<Line> lines = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;

        for (Object obj : items) {
            if (!(obj instanceof Map<?,?> item)) throw new IllegalArgumentException("Invalid order line.");
            long menuId = number(item.get("menuItemId"));
            int qty = Math.toIntExact(number(item.get("quantity")));
            if (qty < 1) throw new IllegalArgumentException("Quantity must be at least 1.");
            List<Map<String,Object>> found = db.queryForList(
                "SELECT id,name,price FROM menu_items WHERE id=? AND active=TRUE", menuId);
            if (found.isEmpty()) throw new IllegalArgumentException("Menu item not found or inactive: " + menuId);
            Map<String,Object> m = found.get(0);
            BigDecimal price = (BigDecimal)m.get("price");
            lines.add(new Line(menuId,qty,(String)m.get("name"),price));
            total = total.add(price.multiply(BigDecimal.valueOf(qty)));
        }

        // Validate all recipe stock before deducting any ingredient.
        Map<Long,BigDecimal> required = new LinkedHashMap<>();
        for (Line line : lines) {
            List<Map<String,Object>> recipe = db.queryForList(
                "SELECT ingredient_id,quantity_required FROM recipes WHERE menu_item_id=?", line.menuId());
            if (recipe.isEmpty()) throw new IllegalStateException("Recipe is missing for " + line.name());
            for (Map<String,Object> r : recipe) {
                long ingId = ((Number)r.get("ingredient_id")).longValue();
                BigDecimal each = (BigDecimal)r.get("quantity_required");
                required.merge(ingId, each.multiply(BigDecimal.valueOf(line.qty())), BigDecimal::add);
            }
        }
        for (Map.Entry<Long,BigDecimal> e : required.entrySet()) {
            List<Map<String,Object>> stockRows = db.queryForList(
                "SELECT name,stock FROM ingredients WHERE id=? FOR UPDATE", e.getKey());
            if (stockRows.isEmpty()) throw new IllegalStateException("Recipe ingredient does not exist.");
            BigDecimal stock = (BigDecimal)stockRows.get(0).get("stock");
            if (stock.compareTo(e.getValue()) < 0)
                throw new IllegalStateException("Insufficient stock for " + stockRows.get(0).get("name")
                    + ". Required: " + e.getValue() + ", available: " + stock);
        }

        db.update("INSERT INTO customer_orders(customer_name,total) VALUES(?,?)", customer,total);
        Long orderId = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        for (Line line : lines) {
            db.update("INSERT INTO order_lines(order_id,menu_item_id,item_name,quantity,unit_price,line_total) VALUES(?,?,?,?,?,?)",
                orderId,line.menuId(),line.name(),line.qty(),line.price(),
                line.price().multiply(BigDecimal.valueOf(line.qty())));
        }
        for (Map.Entry<Long,BigDecimal> e : required.entrySet()) {
            db.update("UPDATE ingredients SET stock=stock-? WHERE id=?",e.getValue(),e.getKey());
            List<Map<String,Object>> row = db.queryForList("SELECT stock,threshold_qty FROM ingredients WHERE id=?",e.getKey());
            BigDecimal stock = (BigDecimal)row.get(0).get("stock");
            BigDecimal threshold = (BigDecimal)row.get(0).get("threshold_qty");
            if (stock.compareTo(threshold) < 0) {
                Integer pending = db.queryForObject(
                    "SELECT COUNT(*) FROM purchase_orders WHERE ingredient_id=? AND status='PENDING'",Integer.class,e.getKey());
                if (pending == 0) {
                    BigDecimal suggested = threshold.multiply(BigDecimal.valueOf(2)).subtract(stock);
                    if (suggested.signum() <= 0) suggested = threshold;
                    db.update("INSERT INTO purchase_orders(ingredient_id,quantity,status) VALUES(?,?,'PENDING')",e.getKey(),suggested);
                }
            }
        }
        return ResponseEntity.status(201).body(Map.of("orderId",orderId,"total",total,"message","Order placed, bill generated and stock updated."));
    }

    @GetMapping("/orders")
    List<Map<String,Object>> orders() {
        return db.queryForList("SELECT id,customer_name AS customerName,total,status,created_at AS createdAt FROM customer_orders ORDER BY id DESC LIMIT 100");
    }

    @GetMapping("/orders/{id}")
    Map<String,Object> order(@PathVariable long id) {
        List<Map<String,Object>> heads = db.queryForList("SELECT id,customer_name AS customerName,total,status,created_at AS createdAt FROM customer_orders WHERE id=?",id);
        if (heads.isEmpty()) throw new IllegalArgumentException("Order not found.");
        Map<String,Object> result = new LinkedHashMap<>(heads.get(0));
        result.put("items",db.queryForList("SELECT item_name AS itemName,quantity,unit_price AS unitPrice,line_total AS lineTotal FROM order_lines WHERE order_id=?",id));
        return result;
    }

    @GetMapping("/purchase-orders")
    List<Map<String,Object>> purchaseOrders() {
        return db.queryForList("SELECT p.id,p.ingredient_id AS ingredientId,i.name AS ingredientName,i.unit,p.quantity,p.status,p.created_at AS createdAt " +
            "FROM purchase_orders p JOIN ingredients i ON i.id=p.ingredient_id ORDER BY p.id DESC");
    }

    @PostMapping("/invoices")
    @Transactional
    ResponseEntity<?> recordInvoice(@RequestBody Map<String,Object> b) {
        long poId = number(b.get("purchaseOrderId"));
        String invoiceNo = requiredText(b,"invoiceNumber");
        BigDecimal qty = decimal(b.get("receivedQuantity"));
        BigDecimal price = decimal(b.get("unitPrice"));
        if (qty.signum() <= 0 || price.signum() < 0) throw new IllegalArgumentException("Enter a valid received quantity and unit price.");
        List<Map<String,Object>> po = db.queryForList("SELECT ingredient_id,status FROM purchase_orders WHERE id=? FOR UPDATE",poId);
        if (po.isEmpty()) throw new IllegalArgumentException("Purchase order not found.");
        long ingredientId = ((Number)po.get(0).get("ingredient_id")).longValue();
        BigDecimal amount = qty.multiply(price);
        db.update("INSERT INTO supplier_invoices(purchase_order_id,invoice_number,ingredient_id,received_quantity,unit_price,amount) VALUES(?,?,?,?,?,?)",
            poId,invoiceNo,ingredientId,qty,price,amount);
        db.update("UPDATE ingredients SET stock=stock+?,unit_cost=? WHERE id=?",qty,price,ingredientId);
        db.update("UPDATE purchase_orders SET status='RECEIVED' WHERE id=?",poId);
        return ResponseEntity.status(201).body(Map.of("message","Invoice recorded and stock updated.","invoiceAmount",amount));
    }

    @GetMapping("/invoices")
    List<Map<String,Object>> invoices() {
        return db.queryForList("SELECT s.id,s.invoice_number AS invoiceNumber,i.name AS ingredientName,s.received_quantity AS receivedQuantity,s.unit_price AS unitPrice,s.amount,s.created_at AS createdAt FROM supplier_invoices s JOIN ingredients i ON i.id=s.ingredient_id ORDER BY s.id DESC");
    }

    @GetMapping("/cash-account")
    Map<String,Object> cashAccount() {
        BigDecimal balance = db.queryForObject("SELECT balance FROM cash_account WHERE id=1", BigDecimal.class);
        return Map.of("balance",balance);
    }

    @PostMapping("/supplier-payments")
    @Transactional
    ResponseEntity<?> issueCheque(@RequestBody Map<String,Object> b) {
        long invoiceId = number(b.get("invoiceId"));
        String chequeNo = requiredText(b,"chequeNumber");
        List<Map<String,Object>> invoice = db.queryForList(
            "SELECT amount FROM supplier_invoices WHERE id=?", invoiceId);
        if (invoice.isEmpty()) throw new IllegalArgumentException("Supplier invoice not found.");
        BigDecimal amount = (BigDecimal)invoice.get(0).get("amount");
        BigDecimal balance = db.queryForObject(
            "SELECT balance FROM cash_account WHERE id=1 FOR UPDATE", BigDecimal.class);
        if (balance.compareTo(amount) < 0)
            throw new IllegalStateException("Insufficient cash balance. Cheque was not issued.");
        db.update("INSERT INTO supplier_payments(invoice_id,cheque_number,amount,status) VALUES(?,?,?,'CHEQUE ISSUED')",
            invoiceId,chequeNo,amount);
        db.update("UPDATE cash_account SET balance=balance-? WHERE id=1",amount);
        return ResponseEntity.status(201).body(Map.of("message","Cheque issued against supplier invoice.",
            "chequeNumber",chequeNo,"amount",amount,"remainingCash",balance.subtract(amount)));
    }

    @GetMapping("/supplier-payments")
    List<Map<String,Object>> supplierPayments() {
        return db.queryForList("SELECT p.id,p.cheque_number AS chequeNumber,s.invoice_number AS invoiceNumber,p.amount,p.status,p.created_at AS createdAt FROM supplier_payments p JOIN supplier_invoices s ON s.id=p.invoice_id ORDER BY p.id DESC");
    }

    @PostMapping("/expenses")
    ResponseEntity<?> addExpense(@RequestBody Map<String,Object> b) {
        String desc = requiredText(b,"description");
        BigDecimal amount = decimal(b.get("amount"));
        if (amount.signum() <= 0) throw new IllegalArgumentException("Expense must be greater than zero.");
        LocalDate date = b.get("expenseDate") == null ? LocalDate.now() : LocalDate.parse(b.get("expenseDate").toString());
        db.update("INSERT INTO expenses(description,amount,expense_date) VALUES(?,?,?)",desc,amount,date);
        return ResponseEntity.status(201).body(Map.of("message","Expense recorded."));
    }

    @GetMapping("/reports")
    Map<String,Object> report(@RequestParam(defaultValue="") String month) {
        String selected = month.isBlank() ? LocalDate.now().toString().substring(0,7) : month;
        BigDecimal sales = db.queryForObject("SELECT COALESCE(SUM(total),0) FROM customer_orders WHERE DATE_FORMAT(created_at,'%Y-%m')=?",BigDecimal.class,selected);
        BigDecimal manualExpenses = db.queryForObject("SELECT COALESCE(SUM(amount),0) FROM expenses WHERE DATE_FORMAT(expense_date,'%Y-%m')=?",BigDecimal.class,selected);
        BigDecimal supplierExpenses = db.queryForObject("SELECT COALESCE(SUM(amount),0) FROM supplier_invoices WHERE DATE_FORMAT(created_at,'%Y-%m')=?",BigDecimal.class,selected);
        BigDecimal expenses = manualExpenses.add(supplierExpenses);
        Integer count = db.queryForObject("SELECT COUNT(*) FROM customer_orders WHERE DATE_FORMAT(created_at,'%Y-%m')=?",Integer.class,selected);
        return Map.of("month",selected,"sales",sales,"expenses",expenses,"orders",count,"net",sales.subtract(expenses));
    }

    private static String requiredText(Map<String,Object> b,String key) {
        String v = Objects.toString(b.get(key),"").trim();
        if (v.isEmpty()) throw new IllegalArgumentException(key + " is required.");
        return v;
    }
    private static BigDecimal decimal(Object v) {
        try { return new BigDecimal(Objects.toString(v,"0")); }
        catch (Exception ex) { throw new IllegalArgumentException("A numeric value is invalid."); }
    }
    private static long number(Object v) {
        try { return Long.parseLong(Objects.toString(v)); }
        catch (Exception ex) { throw new IllegalArgumentException("An ID or quantity is invalid."); }
    }
}

@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler({IllegalArgumentException.class,IllegalStateException.class})
    ResponseEntity<Map<String,String>> badRequest(RuntimeException ex) {
        return ResponseEntity.badRequest().body(Map.of("error",ex.getMessage()));
    }
    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<Map<String,String>> duplicate(Exception ex) {
        return ResponseEntity.badRequest().body(Map.of("error","A record with this name or invoice number already exists."));
    }
}
