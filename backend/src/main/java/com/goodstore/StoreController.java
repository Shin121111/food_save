package com.goodstore;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class StoreController {
    private final JdbcTemplate db;
    private final RememberMeService rememberMe;
    private final SecureRandom random = new SecureRandom();
    private final ZoneId zone;
    private final TransactionTemplate transaction;
    private final LoginThrottle throttle = new LoginThrottle();
    // Realistic limits, so totals cannot overflow and one customer cannot take a whole shop's stock.
    private static final int MAX_PRICE = 1_000_000, MAX_STOCK = 9_999, MAX_PER_BOOKING = 20;
    // Compared when the email has no account, so the response time does not show which emails exist.
    private final String dummyHash;
    public StoreController(JdbcTemplate db, RememberMeService rememberMe, PlatformTransactionManager transactions, @Value("${app.time-zone}") String timeZone) {
        this.db = db; this.rememberMe = rememberMe; this.transaction = new TransactionTemplate(transactions); this.zone = ZoneId.of(timeZone); this.dummyHash = newHash("not-a-real-password");
    }
    // The shop's local time now. Deadlines are saved as local times, so compare with this, not MySQL NOW().
    private LocalDateTime now() { return LocalDateTime.now(zone); }

    private ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
    private String required(Map<String, Object> data, String key, int max) {
        String value = String.valueOf(data.getOrDefault(key, "")).trim();
        if (value.isEmpty() || value.length() > max || value.equals("null")) throw bad("Invalid " + key);
        return value;
    }
    private int positive(Map<String, Object> data, String key) { return number(data, key, 1, Integer.MAX_VALUE); }
    private int number(Map<String, Object> data, String key, int min, int max) {
        // Owners see these reasons on the page, so they name the field in plain words.
        String message = switch (key) {
            case "originalPrice", "salePrice" -> "Prices must be whole yen from 1 to 1,000,000.";
            case "quantity" -> max == MAX_PER_BOOKING ? "Please choose between 1 and 20 portions." : "Portions must be a whole number up to 9,999.";
            default -> "Invalid " + key;
        };
        try { int value = Integer.parseInt(required(data, key, 10)); if (value < min || value > max) throw bad(message); return value; }
        catch (NumberFormatException e) { throw bad(message); }
    }
    private Object customerId(HttpServletRequest request) { HttpSession session = request.getSession(false); return session == null ? null : session.getAttribute("customerId"); }
    private String customerToken(HttpServletRequest request) { HttpSession session = request.getSession(false); return session == null ? null : (String) session.getAttribute("customerToken"); }
    private ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
    private String hash(String password, byte[] salt) {
        try { PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 210000, 256); return Base64.getEncoder().encodeToString(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded()); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
    private String newHash(String password) { byte[] salt = new byte[16]; random.nextBytes(salt); return Base64.getEncoder().encodeToString(salt) + ":" + hash(password, salt); }
    // True when the email has an account of the other type and the password is right for it.
    private boolean otherAccountMatches(String sql, String email, String password) { return db.queryForList(sql, String.class, email).stream().anyMatch(stored -> verify(password, stored)); }
    private boolean verify(String password, String stored) {
        try { String[] parts = stored.split(":"); return MessageDigest.isEqual(hash(password, Base64.getDecoder().decode(parts[0])).getBytes(StandardCharsets.UTF_8), parts[1].getBytes(StandardCharsets.UTF_8)); }
        catch (Exception e) { return false; }
    }
    private long insert(String sql, Object... values) {
        KeyHolder key = new GeneratedKeyHolder();
        db.update(connection -> { var statement = connection.prepareStatement(sql, new String[]{"id"}); for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]); return statement; }, key);
        return key.getKey().longValue();
    }
    private long shop(HttpSession session) {
        Object id = session.getAttribute("shopId");
        if (!(id instanceof Long)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in");
        return (Long) id;
    }
    // Registration hashes the password before it opens a transaction, so slow hashing does not hold a database connection.
    private void emailIsFree(String email) {
        if (!db.queryForList("SELECT id FROM gs_owners WHERE email = ?", email).isEmpty() || !db.queryForList("SELECT id FROM gs_customers WHERE email = ?", email).isEmpty()) throw conflict("Email already registered");
    }
    @PostMapping("/register")
    public Map<String, Object> register(@RequestBody Map<String, Object> input, HttpServletRequest request, HttpServletResponse response) {
        String name = required(input, "shopName", 150), email = required(input, "email", 254).toLowerCase(java.util.Locale.ROOT), password = required(input, "password", 128);
        if (!email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$") || password.length() < 10) throw bad("Enter a valid email and a password of at least 10 characters");
        emailIsFree(email);
        String passwordHash = newHash(password);
        long id;
        try {
            id = transaction.execute(status -> {
                long shopId = insert("INSERT INTO gs_shops(name) VALUES (?)", name);
                insert("INSERT INTO gs_owners(shop_id,email,password_hash) VALUES (?,?,?)", shopId, email, passwordHash);
                return shopId;
            });
        } catch (DuplicateKeyException e) { throw conflict("Email already registered"); }
        HttpSession session = request.getSession(true); request.changeSessionId(); session.setAttribute("shopId", id);
        rememberMe.setRemembered(request, response, "OWNER", id, Boolean.TRUE.equals(input.get("rememberMe")));
        return Map.of("shopName", name);
    }
    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody Map<String, Object> input, HttpServletRequest request, HttpServletResponse response) {
        String email = required(input, "email", 254).toLowerCase(java.util.Locale.ROOT), password = required(input, "password", 128);
        throttle.check("OWNER:" + email);
        List<Map<String, Object>> rows = db.queryForList("SELECT o.shop_id, o.password_hash, s.name FROM gs_owners o JOIN gs_shops s ON s.id=o.shop_id WHERE o.email=?", email);
        if (!verify(password, rows.isEmpty() ? dummyHash : (String) rows.get(0).get("password_hash")) || rows.isEmpty()) {
            throttle.failed("OWNER:" + email);
            if (otherAccountMatches("SELECT password_hash FROM gs_customers WHERE email=?", email, password)) throw conflict("This is a customer account");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Incorrect email or password");
        }
        throttle.succeeded("OWNER:" + email);
        HttpSession session = request.getSession(true); request.changeSessionId(); session.setAttribute("shopId", ((Number) rows.get(0).get("shop_id")).longValue());
        rememberMe.setRemembered(request, response, "OWNER", ((Number) rows.get(0).get("shop_id")).longValue(), Boolean.TRUE.equals(input.get("rememberMe")));
        return Map.of("shopName", rows.get(0).get("name"));
    }
    @PostMapping("/logout") public Map<String, Boolean> logout(HttpServletRequest request, HttpServletResponse response) { rememberMe.logout(request,response,"OWNER"); HttpSession session=request.getSession(false); if(session!=null) { session.removeAttribute("shopId"); request.changeSessionId(); } return Map.of("ok", true); }
    private void attachGuestBookings(HttpSession session, long customerId) {
        String token = (String) session.getAttribute("customerToken");
        if (token != null) {
            db.update("INSERT INTO gs_customer_bookings(booking_id,customer_id) SELECT b.id, ? FROM gs_bookings b LEFT JOIN gs_customer_bookings cb ON cb.booking_id=b.id WHERE b.customer_token=? AND cb.booking_id IS NULL", customerId, token);
            session.removeAttribute("customerToken");
        }
    }
    @PostMapping("/customer/register")
    public Map<String, Object> customerRegister(@RequestBody Map<String, Object> input, HttpServletRequest request, HttpServletResponse response) {
        String name = required(input, "name", 150), email = required(input, "email", 254).toLowerCase(java.util.Locale.ROOT), password = required(input, "password", 128);
        if (!email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$") || password.length() < 10) throw bad("Enter a valid email and a password of at least 10 characters");
        emailIsFree(email);
        String passwordHash = newHash(password);
        long id;
        try {
            id = transaction.execute(status -> {
                return insert("INSERT INTO gs_customers(name,email,password_hash) VALUES (?,?,?)", name, email, passwordHash);
            });
        } catch (DuplicateKeyException e) { throw conflict("Email already registered"); }
        HttpSession session = request.getSession(true);
        request.changeSessionId();
        attachGuestBookings(session, id);
        session.setAttribute("customerId", id);
        rememberMe.setRemembered(request, response, "CUSTOMER", id, Boolean.TRUE.equals(input.get("rememberMe")));
        return Map.of("name", name, "email", email);
    }
    @PostMapping("/customer/login")
    public Map<String, Object> customerLogin(@RequestBody Map<String, Object> input, HttpServletRequest request, HttpServletResponse response) {
        String email = required(input, "email", 254).toLowerCase(java.util.Locale.ROOT), password = required(input, "password", 128);
        throttle.check("CUSTOMER:" + email);
        List<Map<String, Object>> rows = db.queryForList("SELECT c.id,c.name,c.password_hash FROM gs_customers c WHERE c.email=? AND NOT EXISTS (SELECT 1 FROM gs_owners o WHERE o.email=c.email)", email);
        if (!verify(password, rows.isEmpty() ? dummyHash : (String) rows.get(0).get("password_hash")) || rows.isEmpty()) {
            throttle.failed("CUSTOMER:" + email);
            if (otherAccountMatches("SELECT password_hash FROM gs_owners WHERE email=?", email, password)) throw conflict("This is a shop owner account");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Incorrect email or password");
        }
        throttle.succeeded("CUSTOMER:" + email);
        long id = ((Number) rows.get(0).get("id")).longValue();
        HttpSession session = request.getSession(true);
        request.changeSessionId();
        attachGuestBookings(session, id);
        session.setAttribute("customerId", id);
        rememberMe.setRemembered(request, response, "CUSTOMER", id, Boolean.TRUE.equals(input.get("rememberMe")));
        return Map.of("name", rows.get(0).get("name"), "email", email);
    }
    @GetMapping("/customer/me")
    public Map<String, Object> customerMe(HttpServletRequest request) {
        Object id = customerId(request);
        if (!(id instanceof Long)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in");
        List<Map<String, Object>> rows = db.queryForList("SELECT name,email FROM gs_customers WHERE id=?", id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in");
        return rows.get(0);
    }
    @PostMapping("/customer/logout") public Map<String, Boolean> customerLogout(HttpServletRequest request, HttpServletResponse response) { rememberMe.logout(request,response,"CUSTOMER"); HttpSession session=request.getSession(false); if(session!=null) { session.removeAttribute("customerId"); session.removeAttribute("customerToken"); request.changeSessionId(); } return Map.of("ok", true); }
    @GetMapping("/owner/me") public Map<String, Object> me(HttpSession session) { return Map.of("shopName", db.queryForObject("SELECT name FROM gs_shops WHERE id=?", String.class, shop(session))); }
    @GetMapping("/items") public List<Map<String, Object>> items() { return db.queryForList("SELECT i.id, i.name, s.name AS shopName, i.quantity, i.original_price AS originalPrice, i.sale_price AS salePrice, i.deadline, i.sold_out AS soldOut, CONCAT('/api/items/',i.id,'/image') AS photo FROM gs_items i JOIN gs_shops s ON s.id=i.shop_id WHERE i.deleted=FALSE AND i.deadline>? ORDER BY i.id DESC", now()); }
    @GetMapping("/owner/items") public List<Map<String, Object>> ownerItems(HttpSession session) { return db.queryForList("SELECT i.id, i.name, i.quantity, i.original_price AS originalPrice, i.sale_price AS salePrice, i.deadline, i.sold_out AS soldOut, CONCAT('/api/items/',i.id,'/image') AS photo, u.uploaded_at AS uploadedAt, COALESCE(DATE_ADD(u.uploaded_at, INTERVAL 48 HOUR), i.deadline) AS deadlineMax, (i.deadline<=?) AS expired FROM gs_items i LEFT JOIN gs_item_uploads u ON u.item_id=i.id WHERE i.shop_id=? AND i.deleted=FALSE ORDER BY i.id DESC", now(), shop(session)); }
    @GetMapping(value="/items/{id}/image", produces="image/jpeg") public byte[] image(@PathVariable long id) { List<byte[]> rows = db.query("SELECT image FROM gs_items WHERE id=? AND deleted=FALSE", (rs, n) -> rs.getBytes(1), id); if (rows.isEmpty() || rows.get(0)==null) throw new ResponseStatusException(HttpStatus.NOT_FOUND); return rows.get(0); }
    @GetMapping(value="/items/{id}/images/{position}", produces="image/jpeg")
    public byte[] extraImage(@PathVariable long id, @PathVariable int position) {
        List<byte[]> rows = db.query("SELECT p.image FROM gs_item_images p JOIN gs_items i ON i.id=p.item_id WHERE p.item_id=? AND p.position=? AND i.deleted=FALSE", (rs, n) -> rs.getBytes(1), id, position);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.get(0);
    }
    private byte[] photo(Map<String, Object> input) {
        String value = required(input, "photo", 4500000);
        if (!value.startsWith("data:image/jpeg;base64,")) throw bad("Please choose an image file.");
        try { byte[] bytes = Base64.getDecoder().decode(value.substring(value.indexOf(',')+1)); if (bytes.length < 3 || bytes.length > 3000000 || bytes[0] != (byte)0xff || bytes[1] != (byte)0xd8) throw bad("Invalid photo"); return bytes; }
        catch (IllegalArgumentException e) { throw bad("Invalid photo"); }
    }
    private LocalDateTime deadline(Map<String, Object> input, LocalDateTime now, LocalDateTime maximum) {
        try {
            LocalDateTime value = LocalDateTime.parse(required(input, "deadline", 30));
            if (!value.isAfter(now)) throw bad("The deadline must be in the future.");
            if (value.isAfter(maximum)) throw bad("Choose a deadline within 48 hours of upload.");
            return value;
        } catch (java.time.format.DateTimeParseException e) { throw bad("Please choose a valid deadline."); }
    }
    // Keep the first image in gs_items for older products and older clients.
    private void savePhotos(long id, long shopId, Object rawPhotos) {
        if (!(rawPhotos instanceof List<?> photos) || photos.isEmpty() || photos.size() > 3) throw bad("Choose one to three photos.");
        List<byte[]> oldPhotos = new ArrayList<>();
        // The list matches /photos: the first photo only when it exists, then the extra photos.
        byte[] first = db.queryForObject("SELECT image FROM gs_items WHERE id=? AND shop_id=?", byte[].class, id, shopId);
        if (first != null) oldPhotos.add(first);
        oldPhotos.addAll(db.query("SELECT image FROM gs_item_images WHERE item_id=? ORDER BY position", (rs, n) -> rs.getBytes(1), id));
        List<byte[]> newPhotos = new ArrayList<>();
        for (Object value : photos) {
            if (value instanceof Number number) {
                int index = number.intValue();
                if (index < 0 || index >= oldPhotos.size() || number.doubleValue() != index) throw bad("Invalid photo");
                newPhotos.add(oldPhotos.get(index));
            } else if (value instanceof String text) newPhotos.add(photo(Map.of("photo", text)));
            else throw bad("Invalid photo");
        }
        db.update("UPDATE gs_items SET image=? WHERE id=? AND shop_id=?", newPhotos.get(0), id, shopId);
        db.update("DELETE FROM gs_item_images WHERE item_id=?", id);
        for (int i = 1; i < newPhotos.size(); i++) db.update("INSERT INTO gs_item_images(item_id,position,image) VALUES (?,?,?)", id, i, newPhotos.get(i));
    }
    @GetMapping("/items/{id}/photos")
    public List<String> photoUrls(@PathVariable long id) {
        List<Boolean> item = db.query("SELECT image IS NOT NULL FROM gs_items WHERE id=? AND deleted=FALSE", (rs, n) -> rs.getBoolean(1), id);
        if (item.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        List<String> urls = new ArrayList<>();
        if (item.get(0)) urls.add("/api/items/" + id + "/image");
        List<Integer> positions = db.queryForList("SELECT position FROM gs_item_images WHERE item_id=? ORDER BY position", Integer.class, id);
        for (int position : positions) urls.add("/api/items/" + id + "/images/" + position);
        return urls;
    }
    @PostMapping("/owner/items") @Transactional public Map<String, Object> add(@RequestBody Map<String, Object> input, HttpSession session) {
        long shopId=shop(session); String name=required(input,"name",150); int quantity=number(input,"quantity",1,MAX_STOCK), original=number(input,"originalPrice",1,MAX_PRICE), sale=number(input,"salePrice",1,MAX_PRICE); if(sale>original) throw bad("The sale price must not be more than the original price.");
        Object photos = input.get("photos");
        byte[] first = photos instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof String text ? photo(Map.of("photo", text)) : photo(input);
        // Save the same upload time used to calculate the first 48-hour limit.
        LocalDateTime uploadedAt = now();
        LocalDateTime until = deadline(input, uploadedAt, uploadedAt.plusHours(48));
        long id=insert("INSERT INTO gs_items(shop_id,name,quantity,original_price,sale_price,deadline,image) VALUES (?,?,?,?,?,?,?)",shopId,name,quantity,original,sale,until,first);
        db.update("INSERT INTO gs_item_uploads(item_id,uploaded_at) VALUES (?,?)", id, uploadedAt);
        if (photos != null) savePhotos(id, shopId, photos);
        return Map.of("id",id);
    }
    @PutMapping("/owner/items/{id}") @Transactional public Map<String, Boolean> update(@PathVariable long id, @RequestBody Map<String,Object> input, HttpSession session) {
        long sid=shop(session); String name=required(input,"name",150); int quantity=number(input,"quantity",0,MAX_STOCK), original=number(input,"originalPrice",1,MAX_PRICE), sale=number(input,"salePrice",1,MAX_PRICE); if(sale>original) throw bad("The sale price must not be more than the original price.");
        // For older items without an upload time, keep their existing deadline as the limit.
        List<LocalDateTime> limits = db.query("SELECT COALESCE(DATE_ADD(u.uploaded_at, INTERVAL 48 HOUR), i.deadline) AS max_deadline FROM gs_items i LEFT JOIN gs_item_uploads u ON u.item_id=i.id WHERE i.id=? AND i.shop_id=? AND i.deleted=FALSE FOR UPDATE", (rs, n) -> rs.getTimestamp("max_deadline").toLocalDateTime(), id, sid);
        if (limits.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        LocalDateTime until=deadline(input, now(), limits.get(0));
        // The edit form sends the stock it showed. If bookings changed it since, saving would sell those portions again.
        // When the portions were not changed, the stock is left as it is. When they were, the save needs the stock the page showed.
        boolean checkStock = input.get("expectedQuantity") != null;
        int expected = checkStock ? number(input,"expectedQuantity",0,Integer.MAX_VALUE) : 0;
        boolean soldOut = Boolean.TRUE.equals(input.get("soldOut"));
        int count = checkStock && quantity == expected
            ? db.update("UPDATE gs_items SET name=?,original_price=?,sale_price=?,deadline=?,sold_out=? WHERE id=? AND shop_id=? AND deleted=FALSE",name,original,sale,until,soldOut,id,sid)
            : db.update("UPDATE gs_items SET name=?,quantity=?,original_price=?,sale_price=?,deadline=?,sold_out=? WHERE id=? AND shop_id=? AND deleted=FALSE" + (checkStock ? " AND quantity=?" : ""),
                checkStock ? new Object[]{name,quantity,original,sale,until,soldOut,id,sid,expected} : new Object[]{name,quantity,original,sale,until,soldOut,id,sid});
        if(count==0 && checkStock) throw conflict("Customers booked this item while you were editing. Reload the page and check the number of portions.");
        if(count==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if(input.containsKey("photos")) savePhotos(id, sid, input.get("photos"));
        else if(input.containsKey("photo")) db.update("UPDATE gs_items SET image=? WHERE id=? AND shop_id=?",photo(input),id,sid);
        return Map.of("ok",true);
    }
    // Mark sold out or available. It never changes the stock, so bookings made after the page loaded stay counted.
    @PostMapping("/owner/items/{id}/sold-out") public Map<String, Boolean> soldOut(@PathVariable long id, @RequestBody Map<String,Object> input, HttpSession session) {
        if (!(input.get("soldOut") instanceof Boolean value)) throw bad("Invalid soldOut");
        if (db.update("UPDATE gs_items SET sold_out=? WHERE id=? AND shop_id=? AND deleted=FALSE", value, id, shop(session)) == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return Map.of("ok", true);
    }
    // Deleting an item cancels its open bookings, so customers are told and do not come for food that is gone.
    @DeleteMapping("/owner/items/{id}") @Transactional public Map<String, Boolean> delete(@PathVariable long id,HttpSession session) {
        if(db.update("UPDATE gs_items SET deleted=TRUE WHERE id=? AND shop_id=?",id,shop(session))==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        List<Long> open = db.queryForList("SELECT id FROM gs_bookings WHERE item_id=? AND status='REQUESTED' FOR UPDATE", Long.class, id);
        for (long bookingId : open) {
            db.update("UPDATE gs_bookings SET status='CANCELLED_BY_SHOP' WHERE id=?", bookingId);
            db.update("INSERT INTO gs_booking_notifications(booking_id,status) VALUES (?,?)", bookingId, "CANCELLED_BY_SHOP");
        }
        return Map.of("ok",true);
    }
    @PostMapping("/bookings") @Transactional public Map<String, Object> book(@RequestBody Map<String,Object> input,HttpSession session) {
        // Only signed-in customers can reserve. Name and email come from the account, so the page asks for nothing.
        Object customerId=session.getAttribute("customerId");
        if(!(customerId instanceof Long)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Please sign in to reserve");
        var account=db.queryForList("SELECT name,email FROM gs_customers WHERE id=?",customerId);
        if(account.isEmpty()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Please sign in to reserve");
        long id=positive(input,"itemId"); int qty=number(input,"quantity",1,MAX_PER_BOOKING); String name=(String)account.get(0).get("name"), email=(String)account.get(0).get("email"), phone="";
        var rows=db.queryForList("SELECT sale_price FROM gs_items WHERE id=? AND deleted=FALSE AND sold_out=FALSE AND deadline>? AND quantity>=? FOR UPDATE",id,now(),qty); if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT,"Item unavailable or insufficient quantity");
        String token=(String)session.getAttribute("customerToken"); if(token==null) { byte[] bytes=new byte[32]; random.nextBytes(bytes); token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); session.setAttribute("customerToken",token); }
        int price=((Number)rows.get(0).get("sale_price")).intValue(); db.update("UPDATE gs_items SET quantity=quantity-? WHERE id=?",qty,id); long bookingId=insert("INSERT INTO gs_bookings(item_id,customer_token,customer_name,customer_email,customer_phone,quantity,unit_price) VALUES (?,?,?,?,?,?,?)",id,token,name,email,phone,qty,price); db.update("INSERT INTO gs_customer_bookings(booking_id,customer_id) VALUES (?,?)",bookingId,customerId); db.update("INSERT INTO gs_owner_booking_notifications(booking_id) VALUES (?)",bookingId); return Map.of("id",bookingId,"totalPrice",(long)price*qty,"status","REQUESTED");
    }
    @GetMapping("/owner/bookings") public List<Map<String,Object>> ownerBookings(HttpSession session) { return db.queryForList("SELECT b.id,b.customer_name AS customerName,i.name AS productName,b.quantity,b.quantity*b.unit_price AS totalPrice,b.status,b.created_at AS reservedAt FROM gs_bookings b JOIN gs_items i ON b.item_id=i.id WHERE i.shop_id=? ORDER BY b.id DESC",shop(session)); }
    @GetMapping("/owner/bookings/notifications")
    public List<Map<String,Object>> ownerNotifications(HttpSession session) {
        return db.queryForList("SELECT n.id,n.booking_id AS bookingId FROM gs_owner_booking_notifications n JOIN gs_bookings b ON n.booking_id=b.id JOIN gs_items i ON b.item_id=i.id WHERE i.shop_id=? AND n.read_at IS NULL ORDER BY n.id",shop(session));
    }
    @PostMapping("/owner/bookings/notifications/read") @Transactional
    public Map<String,Boolean> markOwnerNotificationsRead(@RequestBody Map<String,Object> input,HttpSession session) {
        long shopId=shop(session);
        Object raw=input.get("ids");
        if(!(raw instanceof List<?> ids) || ids.size()>10000) throw bad("Invalid notification list");
        for(Object value: ids) {
            if(!(value instanceof Number number) || number.longValue()<=0 || number.doubleValue()!=number.longValue()) throw bad("Invalid notification ID");
            db.update("UPDATE gs_owner_booking_notifications n JOIN gs_bookings b ON b.id=n.booking_id JOIN gs_items i ON i.id=b.item_id SET n.read_at=CURRENT_TIMESTAMP WHERE n.id=? AND i.shop_id=? AND n.read_at IS NULL",number.longValue(),shopId);
        }
        return Map.of("ok",true);
    }
    @PostMapping("/owner/bookings/{id}/pickup") @Transactional
    public Map<String, Boolean> pickup(@PathVariable long id,HttpSession session) {
        List<String> statuses = db.query("SELECT b.status FROM gs_bookings b JOIN gs_items i ON b.item_id=i.id WHERE b.id=? AND i.shop_id=? FOR UPDATE", (rs, n) -> rs.getString(1), id, shop(session));
        if(statuses.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if("PICKED_UP".equals(statuses.get(0))) return Map.of("ok",true);
        if(!"REQUESTED".equals(statuses.get(0))) throw conflict("This booking was cancelled");
        db.update("UPDATE gs_bookings SET status='PICKED_UP' WHERE id=?", id);
        db.update("INSERT INTO gs_booking_notifications(booking_id,status) VALUES (?,?)", id, "PICKED_UP");
        return Map.of("ok",true);
    }
    // Cancel an open booking and give its portions back to the item. Used for a mistake, a shop problem or a no-show.
    private void cancelBooking(long bookingId, String status) {
        // Lock the item first, then the booking: the same order as a new booking and an item delete, so they cannot deadlock.
        List<Long> itemIds = db.queryForList("SELECT item_id FROM gs_bookings WHERE id=?", Long.class, bookingId);
        if (itemIds.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        db.queryForList("SELECT id FROM gs_items WHERE id=? FOR UPDATE", itemIds.get(0));
        List<Map<String,Object>> rows = db.queryForList("SELECT item_id, quantity, status FROM gs_bookings WHERE id=? FOR UPDATE", bookingId);
        if (!"REQUESTED".equals(rows.get(0).get("status"))) throw conflict("Only a booking that is waiting for pickup can be cancelled");
        db.update("UPDATE gs_bookings SET status=? WHERE id=?", status, bookingId);
        db.update("UPDATE gs_items SET quantity=quantity+? WHERE id=?", rows.get(0).get("quantity"), rows.get(0).get("item_id"));
    }
    @PostMapping("/owner/bookings/{id}/cancel") @Transactional
    public Map<String, Boolean> ownerCancel(@PathVariable long id, HttpSession session) {
        if (db.queryForList("SELECT b.id FROM gs_bookings b JOIN gs_items i ON b.item_id=i.id WHERE b.id=? AND i.shop_id=?", id, shop(session)).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        cancelBooking(id, "CANCELLED_BY_SHOP");
        db.update("INSERT INTO gs_booking_notifications(booking_id,status) VALUES (?,?)", id, "CANCELLED_BY_SHOP");
        return Map.of("ok", true);
    }
    @PostMapping("/my-bookings/{id}/cancel") @Transactional
    public Map<String, Boolean> customerCancel(@PathVariable long id, HttpServletRequest request) {
        Object customerId = customerId(request);
        if (!(customerId instanceof Long)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in");
        if (db.queryForList("SELECT booking_id FROM gs_customer_bookings WHERE booking_id=? AND customer_id=?", id, customerId).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        cancelBooking(id, "CANCELLED");
        // Show the change to the shop as a new, unread booking update.
        db.update("UPDATE gs_owner_booking_notifications SET read_at=NULL WHERE booking_id=?", id);
        return Map.of("ok", true);
    }
    @GetMapping("/my-bookings/notifications")
    public List<Map<String,Object>> unreadNotifications(HttpServletRequest request) {
        String query="SELECT n.id,n.booking_id AS bookingId FROM gs_booking_notifications n JOIN gs_bookings b ON n.booking_id=b.id ";
        Object customerId=customerId(request);
        if(customerId instanceof Long) return db.queryForList(query+"JOIN gs_customer_bookings cb ON cb.booking_id=b.id WHERE cb.customer_id=? AND n.read_at IS NULL ORDER BY n.id",customerId);
        String token=customerToken(request);
        if(token==null) return List.of();
        return db.queryForList(query+"LEFT JOIN gs_customer_bookings cb ON cb.booking_id=b.id WHERE b.customer_token=? AND cb.booking_id IS NULL AND n.read_at IS NULL ORDER BY n.id",token);
    }
    @PostMapping("/my-bookings/notifications/read") @Transactional
    public Map<String,Boolean> markNotificationsRead(@RequestBody Map<String,Object> input,HttpServletRequest request) {
        Object raw=input.get("ids");
        if(!(raw instanceof List<?> ids) || ids.size()>10000) throw bad("Invalid notification list");
        Object customerId=customerId(request);
        String token=customerToken(request);
        if(!(customerId instanceof Long) && token==null) return Map.of("ok",true);
        for(Object value: ids) {
            if(!(value instanceof Number number) || number.longValue()<=0 || number.doubleValue()!=number.longValue()) throw bad("Invalid notification ID");
            if(customerId instanceof Long) db.update("UPDATE gs_booking_notifications n JOIN gs_customer_bookings cb ON cb.booking_id=n.booking_id SET n.read_at=CURRENT_TIMESTAMP WHERE n.id=? AND cb.customer_id=? AND n.read_at IS NULL",number.longValue(),customerId);
            else db.update("UPDATE gs_booking_notifications n JOIN gs_bookings b ON b.id=n.booking_id LEFT JOIN gs_customer_bookings cb ON cb.booking_id=b.id SET n.read_at=CURRENT_TIMESTAMP WHERE n.id=? AND b.customer_token=? AND cb.booking_id IS NULL AND n.read_at IS NULL",number.longValue(),token);
        }
        return Map.of("ok",true);
    }
    @GetMapping("/my-bookings") public List<Map<String,Object>> myBookings(HttpServletRequest request) {
        // Keep all statuses in history, even when an item has been removed from listings. The deadline is the pickup time limit.
        String details="SELECT b.id,i.name AS foodName,s.name AS shopName,b.quantity,b.unit_price AS salePrice,b.quantity*b.unit_price AS totalPrice,b.status,b.created_at AS bookedAt,i.deadline AS deadline FROM gs_bookings b JOIN gs_items i ON b.item_id=i.id JOIN gs_shops s ON i.shop_id=s.id ";
        Object customerId=customerId(request);
        if(customerId instanceof Long) return db.queryForList(details+"JOIN gs_customer_bookings cb ON cb.booking_id=b.id WHERE cb.customer_id=? ORDER BY b.id DESC",customerId);
        String token=customerToken(request);
        if(token==null) return List.of();
        return db.queryForList(details+"LEFT JOIN gs_customer_bookings cb ON cb.booking_id=b.id WHERE b.customer_token=? AND cb.booking_id IS NULL ORDER BY b.id DESC",token);
    }
}
