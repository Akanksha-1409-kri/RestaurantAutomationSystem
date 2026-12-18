# Restaurant Automation System (RAS)

A full-stack academic project based on Case Study 7, built with:
- **Frontend:** HTML, CSS, JavaScript
- **Backend:** Java 25, Spring Boot, REST API, JDBC
- **Database:** MySQL 8+

## Features
1. Computerized menu and price list.
2. Recipe setup: ingredient and quantity required for each menu item.
3. Ingredient inventory with reorder threshold.
4. Customer order processing and automatic bill generation.
5. Ingredient stock deduction after order confirmation.
6. Automatic purchase order creation when stock falls below threshold.
7. Supplier invoice entry; received quantity is added to stock.
8. Supplier cheque payment, subject to available cash balance.\n9. Monthly sales and expense report (includes supplier invoices and manually recorded expenses).
9. Responsive dashboard and management screens.

## Requirements
- JDK 25 or later
- Maven 3.8+
- MySQL Server 8+

## 1. Create the database
Open MySQL Workbench or MySQL command line and run:

```sql
CREATE DATABASE ras_db;
```

The application runs `schema.sql` and `data.sql` at startup. The sample menu, ingredients and recipes are inserted automatically if not already present.

## 2. Configure database credentials
The default configuration is:
- URL: `jdbc:mysql://localhost:3306/ras_db`
- Username: `root`
- Password: empty

If your MySQL password is not empty, set environment variables before starting:

**Windows PowerShell**
```powershell
$env:DB_USER="root"
$env:DB_PASSWORD="your_mysql_password"
```

**macOS / Linux**
```bash
export DB_USER=root
export DB_PASSWORD='your_mysql_password'
```

You can also edit `src/main/resources/application.properties`.

## 3. Run the application
Open a terminal in the project folder:

```bash
mvn spring-boot:run
```

Then open this URL in your browser:

```text
http://localhost:8080
```

The frontend and backend are served by the same Spring Boot application. No separate frontend server is required.

## 4. Important workflow: set recipes before placing orders
The sample recipes are preloaded for Veg Burger, Paneer Roll and Masala Tea. If you add a new menu item:
1. Open **Menu Management** and add the menu item.
2. Open **Recipe setup** on the same page.
3. Select the menu item and an ingredient.
4. Enter the ingredient quantity needed for one serving.
5. Save each ingredient line required by that menu item.
6. Place the order from **Orders & Billing**.

The system checks all recipe stock before deducting anything. If stock is insufficient, the order is rejected and the stock is not deducted.

## 5. Test the project
Suggested demonstration:
1. Open Dashboard and review the sample figures.
2. Open Menu Management and review the sample menu.
3. Place an order for two Veg Burgers.
4. Check Inventory: buns and patties should be reduced.
5. A purchase order is generated if an ingredient falls below its threshold.
6. Open Purchase & Invoices, record received quantity and invoice number.
7. Check Inventory again: received quantity should be added.
8. Open Sales & Reports and generate a monthly report.
9. Add an expense and regenerate the report.

## REST API summary
| Method | Endpoint | Purpose |
|---|---|---|
| GET | `/api/health` | Health check |
| GET, POST | `/api/menu` | List / add menu items |
| GET, POST | `/api/ingredients` | List / add ingredients |
| GET | `/api/recipes/{menuId}` | View recipe |
| POST | `/api/recipes` | Add or update a recipe ingredient |
| GET, POST | `/api/orders` | List / create customer orders |
| GET | `/api/orders/{id}` | View order bill |
| GET | `/api/purchase-orders` | List purchase orders |
| POST | `/api/invoices` | Record invoice and goods arrival |
| GET | `/api/invoices` | List supplier invoices |
| GET | `/api/cash-account` | View available cash balance |\n| GET, POST | `/api/supplier-payments` | List issued cheques / issue cheque against invoice if cash is sufficient |\n| POST | `/api/expenses` | Record an expense |
| GET | `/api/reports?month=YYYY-MM` | Monthly report |

## Notes / limitations
- This is an educational prototype, not a production point-of-sale system.
- The current version does not include authentication, role-based permissions, tax/GST, refunds, cheque clearing, supplier accounts, or payment gateway integration.
- The prototype starts with a sample cash balance of ₹10,000. Supplier cheque issuance checks this balance and deducts the invoice amount only when sufficient cash is available. This is a simplified academic simulation, not real cheque clearing.
- For a real deployment, add authentication, authorization, database migrations, audit logs, stronger validation, backups, and HTTPS.
