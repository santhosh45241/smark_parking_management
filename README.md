# Smart Parking Lot Management System

A complete, modern **Smart City Desktop Application** built with **Java 17+**, **Java Swing (FlatLaf)**, **MySQL 8+**, **JDBC**, and **Maven**.

- **Domain:** Object-Oriented Programming / Smart City
- **Created by:** hpy.sy
- **Tech Stack:** Java 17+, Java Swing + FlatLaf, MySQL 8+, JDBC, JFreeChart, ZXing, OpenPDF, Apache POI, JUnit 5

---

## Key Features

1. **Secure Role-Based Authentication**
   - Salted `PBKDF2WithHmacSHA256` password hashing (never plain text).
   - `ADMIN` and `OPERATOR` roles with strict permission enforcement and audit logging.
2. **Real-Time Smart City Dashboard**
   - Live slot metrics (Total, Available, Occupied, Reserved, Disabled, Occupancy %), Today/Monthly Revenue, Entry/Exit counts, JFreeChart visualizations, recent activity tabs, and deduplicated Smart Alerts.
3. **OOP Vehicle Management & Auto Slot Allocation**
   - Abstract `Vehicle` hierarchy (`TwoWheeler`, `Car`, `Bus`, `OtherVehicle`, `ElectricVehicle`) demonstrating Encapsulation, Inheritance, Polymorphism, and Abstraction.
   - Input validation, duplicate active-parking prevention, and atomic compatible slot locking (`SELECT ... FOR UPDATE` + MySQL generated unique constraints).
4. **Interactive Visual Parking Layout**
   - Color-coded grid: Green (Available), Red (Occupied), Orange (Reserved), Grey (Disabled).
   - Category filtering, search, occupancy tracking, and Admin slot management (Add/Enable/Disable/Remove).
5. **Vehicle Exit, Billing & Demonstration Payment Module**
   - Search by Vehicle Registration Number, Ticket ID, or uploaded QR image.
   - Exact `LocalDateTime`, `Duration`, and `BigDecimal` billing via `ParkingFeeCalculator` (zero floating-point arithmetic).
   - Atomic transaction for payment confirmation + slot release + receipt generation (`Cash`, `UPI (Demo)`, `Card (Demo)`).
   - *Note:* Payment processing is a demonstration module only; no live bank, UPI, or card gateway is connected.
6. **ZXing QR Digital Tickets & Lost-Ticket Recovery**
   - Non-sensitive QR payloads (`SPLMS|TKT:...|VEH:...|SLOT:...`), PNG/PDF export, printing, duplicate exit rejection, and verified lost-ticket replacement with configurable fee.
7. **Advance Reservations & EV Parking**
   - Overlap-checked reservations, grace-period auto-expiry, arrival check-in conversion.
   - Dedicated EV charging bays and software-simulated EV charging session tracking (no physical OCPP hardware charger control).
8. **Analytics, Reports & Multi-Format Export**
   - 4 JFreeChart analytics charts + 8 live database reports exported to **CSV**, **Excel (`.xlsx`)**, **PDF**, and **Print**.
9. **Employee Management & Persistent Settings**
   - Employee CRUD, role assignment, password reset, security audit logs, configurable tariffs/rules, Light/Dark mode, and DB config overrides.

---

## Default Credentials

> Initialized automatically by `database/parking_management.sql` and `DatabaseInitializer`:

| Role | Username | Default Password |
|------|----------|------------------|
| Administrator | `admin` | `admin123` |
| Operator | `operator` | `operator123` |

Change default passwords after first login via **Employee Management**.

---

## Prerequisites & Setup (Windows)

1. **Java 17+** (tested with OpenJDK 21)
2. **MySQL 8.0+** running on `localhost:3306`
3. **Maven 3.8+** (only required if building from source)

### 1. Database Setup

Either run the SQL script manually:

```sql
SOURCE database/parking_management.sql;
```

Or simply launch the application — `DatabaseInitializer` automatically creates the `parking_management` schema, all 12 tables, default slots, tariff rates, settings, and hashed accounts on first launch.

### 2. Configure Database Credentials (Optional)

Default settings live in `src/main/resources/config.properties` (`localhost:3306`, database `parking_management`, user `root`).

To customize without editing source code:
- Set environment variables: `PARKING_DB_HOST`, `PARKING_DB_PORT`, `PARKING_DB_NAME`, `PARKING_DB_USER`, `PARKING_DB_PASSWORD`
- Or configure via **Settings -> Database Settings** in the app (saved to `%USERPROFILE%\.smart-parking\config.properties`).

---

## Build, Test, and Run

### Build & Run Tests

```powershell
mvn clean test
```

### Build Runnable Fat JAR

```powershell
mvn clean package
```

This creates `target/smart-parking-system.jar`.

### Launch the Application

Double-click `run.bat`, or run from terminal:

```powershell
java -jar target/smart-parking-system.jar
```

---

## Connect Shared Cloud MySQL with Vercel & Desktop App

Both the **Vercel Web Portal** (`api/*.js`) and the **Java Swing Desktop App** support sharing one live Cloud MySQL database (e.g. **TiDB Cloud Serverless**, **Aiven for MySQL**, or **Railway MySQL**):

1. **Create a Cloud MySQL database** (for example, a free **TiDB Cloud** or **Aiven MySQL** cluster) and create/select database `parking_management`.
2. **Add Environment Variables in Vercel Dashboard** (*Project Settings -> Environment Variables*):
   - Either `MYSQL_URL` = `mysql://USER:PASSWORD@HOST:PORT/parking_management`
   - Or individual variables: `MYSQL_HOST`, `MYSQL_PORT`, `MYSQL_DATABASE`, `MYSQL_USER`, `MYSQL_PASSWORD`, `MYSQL_SSL=true`
   - Optional: `AUTH_SECRET` (random secret string for portal session signing)
3. **Redeploy Vercel** (or push to `main`). On the first request to `/api/health` or `/`, Vercel automatically initializes all 13 tables, 36 slots, default tariffs, `admin` / `admin123`, and `operator` / `operator123`.
4. **Point the Java Desktop App to the same Cloud MySQL**: Open **Settings -> Database Settings** inside the Java app (or set `PARKING_DB_HOST`, `PARKING_DB_PORT`, `PARKING_DB_NAME`, `PARKING_DB_USER`, `PARKING_DB_PASSWORD`) and click **Save Database Settings**.

---

## Project Structure

```text
├── pom.xml
├── run.bat
├── README.md
├── database/
│   └── parking_management.sql
└── src/
    ├── main/
    │   ├── java/com/parking/
    │   │   ├── Main.java
    │   │   ├── database/   (DatabaseConnection, DatabaseInitializer)
    │   │   ├── model/      (Vehicle hierarchy, ParkingSlot, ParkingRecord, Payment, Reservation, ...)
    │   │   ├── dao/        (VehicleDAO, ParkingSlotDAO, TransactionDAO, PaymentDAO, ReservationDAO, EmployeeDAO, ...)
    │   │   ├── service/    (ParkingManager, ParkingFeeCalculator, AuthenticationService, ReservationService, QRCodeService, ReportService, NotificationService)
    │   │   ├── ui/         (LoginFrame, MainDashboard, 12 functional Swing panels, ThemeManager, SmartIcons, UIHelper)
    │   │   └── util/       (PasswordUtil, ValidationUtil, PDFGenerator, ExcelExporter)
    │   └── resources/
    │       └── config.properties
    └── test/java/com/parking/
        ├── ParkingFeeCalculatorTest.java
        ├── QRCodeServiceTest.java
        └── ParkingSystemIntegrationTest.java
```
