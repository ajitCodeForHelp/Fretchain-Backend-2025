package com.bt.fretchain.primary.importer;

import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.exception.ResourceNotFoundException;
import com.bt.fretchain.primary.dto.RestaurantItemDTO;
import com.bt.fretchain.primary.dto.ShopItemDTO;
import com.bt.fretchain.primary.pojo.*;
import com.bt.fretchain.primary.pojo.enums.FoodType;
import com.bt.fretchain.primary.repository.*;
import com.bt.fretchain.primary.service.RestaurantItemService;
import com.bt.fretchain.primary.service.ShopItemService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.*;

/**
 * Bulk upload of shop items and restaurant dishes from an Excel file (.xlsx).
 *
 * Every row goes through the same save as the item form (same checks), one row at a time, so one bad row never stops the others.
 * A category or sub-category that does not exist yet is created from its name. A row whose name already exists in the same
 * category is skipped, so uploading the same file twice does not duplicate the catalogue.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StoreItemImportService {

    public static final int MAX_ROWS = 2000;

    private final ShopMasterRepository shopRepository;
    private final ShopCategoryRepository shopCategories;
    private final ShopSubCategoryRepository shopSubCategories;
    private final ShopItemRepository shopItems;
    private final ShopItemService shopItemService;

    private final RestaurantMasterRepository restaurantRepository;
    private final RestaurantCategoryRepository restaurantCategories;
    private final RestaurantSubCategoryRepository restaurantSubCategories;
    private final RestaurantItemRepository restaurantItems;
    private final RestaurantItemService restaurantItemService;

    private final Validator validator;

    // ---------------------------------------------------------------- columns

    private record Col(String title, String note, int width, String... aliases) {}

    private static final List<Col> SHOP_COLS = List.of(
            new Col("Name (EN) *", "Item name in English", 32, "name", "nameen", "itemname", "item"),
            new Col("Name (FR)", "Item name in French (optional)", 28, "namefr"),
            new Col("Category *", "Created if it does not exist yet", 22, "category", "categoryname"),
            new Col("Sub category", "Optional; created if new", 22, "subcategory", "subcategoryname"),
            new Col("Description (EN)", "", 36, "description", "descriptionen"),
            new Col("Description (FR)", "", 30, "descriptionfr"),
            new Col("Price *", "Number, e.g. 2500", 12, "price", "sellingprice", "mrp"),
            new Col("Discount price", "Lower than the price; leave empty for none", 14, "discountprice", "offerprice", "saleprice"),
            new Col("Stock", "Quantity in stock (default 0)", 10, "stock", "stockquantity", "quantity", "qty"),
            new Col("Unit", "e.g. kg, pcs, litre", 10, "unit"),
            new Col("Brand", "", 16, "brand"),
            new Col("SKU", "", 14, "sku"),
            new Col("Weight (kg)", "", 12, "weightkg", "weight"),
            new Col("Search tags", "Comma separated, e.g. flour,wheat", 24, "searchtags", "tags", "keywords"),
            new Col("Available", "Yes or No (default Yes)", 11, "available", "instock"),
            new Col("Featured", "Yes or No (default No)", 10, "featured"),
            new Col("Image URL", "Link to a photo (optional)", 30, "imageurl", "image", "photo"),
            new Col("Item code", "", 12, "itemcode", "code"),
            new Col("Display order", "Smaller numbers first", 12, "displayorder", "order", "sortorder")
    );

    private static final List<Col> RESTAURANT_COLS = List.of(
            new Col("Name (EN) *", "Dish name in English", 32, "name", "nameen", "dishname", "dish", "item"),
            new Col("Name (FR)", "Dish name in French (optional)", 28, "namefr"),
            new Col("Category *", "Menu category; created if new", 22, "category", "categoryname", "menucategory"),
            new Col("Sub category", "Optional; created if new", 22, "subcategory", "subcategoryname"),
            new Col("Description (EN)", "", 36, "description", "descriptionen"),
            new Col("Description (FR)", "", 30, "descriptionfr"),
            new Col("Price *", "Number, e.g. 2500", 12, "price", "sellingprice"),
            new Col("Discount price", "Lower than the price; leave empty for none", 14, "discountprice", "offerprice", "saleprice"),
            new Col("Food type", "VEG, NON_VEG, EGG or BOTH", 12, "foodtype", "type", "veg"),
            new Col("Serving size", "e.g. 1 plate, 500 ml", 14, "servingsize", "serving"),
            new Col("Preparation minutes", "Whole number", 12, "preparationminutes", "preptime", "preparationtime"),
            new Col("Search tags", "Comma separated", 24, "searchtags", "tags", "keywords"),
            new Col("Available", "Yes or No (default Yes)", 11, "available"),
            new Col("Featured", "Yes or No (default No)", 10, "featured"),
            new Col("Image URL", "Link to a photo (optional)", 30, "imageurl", "image", "photo"),
            new Col("Item code", "", 12, "itemcode", "code"),
            new Col("Display order", "Smaller numbers first", 12, "displayorder", "order", "sortorder")
    );

    // --------------------------------------------------------------- template

    public byte[] template(boolean restaurant) {
        List<Col> cols = restaurant ? RESTAURANT_COLS : SHOP_COLS;
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet(restaurant ? "Dishes" : "Items");

            Font bold = wb.createFont();
            bold.setBold(true);
            bold.setColor(IndexedColors.WHITE.getIndex());
            CellStyle head = wb.createCellStyle();
            head.setFont(bold);
            head.setFillForegroundColor(IndexedColors.CORNFLOWER_BLUE.getIndex());
            head.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            head.setAlignment(HorizontalAlignment.CENTER);
            CellStyle note = wb.createCellStyle();
            Font small = wb.createFont();
            small.setItalic(true);
            small.setColor(IndexedColors.GREY_50_PERCENT.getIndex());
            note.setFont(small);
            note.setWrapText(true);

            Row h = sheet.createRow(0);
            Row n = sheet.createRow(1);
            for (int i = 0; i < cols.size(); i++) {
                Cell c = h.createCell(i);
                c.setCellValue(cols.get(i).title());
                c.setCellStyle(head);
                Cell nc = n.createCell(i);
                nc.setCellValue(cols.get(i).note());
                nc.setCellStyle(note);
                sheet.setColumnWidth(i, cols.get(i).width() * 256);
            }
            // two examples the person can overwrite
            String[][] ex = restaurant
                    ? new String[][]{
                    {"Grilled Chicken", "Poulet grillé", "Main dishes", "Chicken", "Half chicken with plantain", "", "4500", "4000", "NON_VEG", "1 plate", "20", "chicken,grill", "Yes", "Yes", "", "D001", "1"},
                    {"Vegetable Soup", "Soupe de légumes", "Starters", "", "Fresh seasonal vegetables", "", "1500", "", "VEG", "1 bowl", "10", "soup", "Yes", "No", "", "D002", "2"}}
                    : new String[][]{
                    {"Wheat Flour 1kg", "Farine de blé 1kg", "Groceries", "Flour", "Fine wheat flour", "", "1200", "1000", "50", "kg", "Golden", "FL-001", "1", "flour,wheat", "Yes", "Yes", "", "I001", "1"},
                    {"Cooking Oil 1L", "Huile de cuisson 1L", "Groceries", "", "Refined cooking oil", "", "1800", "", "30", "litre", "Palm", "OIL-001", "1", "oil", "Yes", "No", "", "I002", "2"}};
            for (int r = 0; r < ex.length; r++) {
                Row row = sheet.createRow(2 + r);
                for (int i = 0; i < ex[r].length; i++) row.createCell(i).setCellValue(ex[r][i]);
            }
            sheet.createFreezePane(0, 2);

            // drop-downs: Yes / No and the food type
            DataValidationHelper dv = sheet.getDataValidationHelper();
            for (int i = 0; i < cols.size(); i++) {
                String t = cols.get(i).title();
                String[] list = null;
                if (t.equals("Available") || t.equals("Featured")) list = new String[]{"Yes", "No"};
                if (t.equals("Food type")) list = new String[]{"VEG", "NON_VEG", "EGG", "BOTH"};
                if (list != null) {
                    DataValidation v = dv.createValidation(dv.createExplicitListConstraint(list), new CellRangeAddressList(2, MAX_ROWS + 1, i, i));
                    v.setShowErrorBox(true);
                    sheet.addValidationData(v);
                }
            }

            Sheet help = wb.createSheet("How to fill");
            String[] lines = {
                    "How to upload " + (restaurant ? "dishes" : "items") + " with Excel",
                    "",
                    "1. Fill one " + (restaurant ? "dish" : "item") + " per row on the first sheet, starting at row 3. Replace or delete the two example rows.",
                    "2. Columns marked * are required: name, category and price.",
                    "3. A category or sub-category that does not exist yet is created automatically from the name you write.",
                    "4. Write prices as plain numbers (2500). A comma or space in the number is also accepted.",
                    "5. A " + (restaurant ? "dish" : "item") + " whose name already exists in the same category is skipped, so you can upload the same file again safely.",
                    "6. Photos: put a link in the Image URL column, or add the photos later from the item screen.",
                    "7. At most " + MAX_ROWS + " rows per file. Keep the header row (row 1) as it is.",
                    "",
                    "After the upload you see how many rows were created and, for any row that was not saved, the reason."
            };
            for (int i = 0; i < lines.length; i++) help.createRow(i).createCell(0).setCellValue(lines[i]);
            help.setColumnWidth(0, 120 * 256);

            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Could not build the Excel template", e);
        }
    }

    // ----------------------------------------------------------------- upload

    /** One row, read from the sheet and cleaned. */
    private static class Line {
        int rowNumber;
        String nameEn, nameFr, category, subCategory, descEn, descFr, unit, brand, sku, tags, imageUrl, itemCode, serving;
        BigDecimal price, discount, weight;
        Integer stock, displayOrder, prepMinutes;
        Boolean available, featured;
        FoodType foodType;
    }

    public ItemImportResult importItems(boolean restaurant, String storeUuid, MultipartFile file, SystemUser user) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Choose an Excel file (.xlsx) first");
        }
        String fname = String.valueOf(file.getOriginalFilename()).toLowerCase(Locale.ROOT);
        if (!fname.endsWith(".xlsx")) {
            throw new BadRequestException("The file must be an Excel .xlsx file (use the template)");
        }
        List<Line> lines;
        List<ItemImportResult.RowMessage> readProblems = new ArrayList<>();
        int total;
        try (InputStream in = file.getInputStream(); Workbook wb = new XSSFWorkbook(in)) {
            Sheet sheet = wb.getSheetAt(0);
            lines = new ArrayList<>();
            total = readSheet(sheet, restaurant ? RESTAURANT_COLS : SHOP_COLS, restaurant, lines, readProblems);
        } catch (BadRequestException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Item upload: unreadable file: {}", e.getMessage());
            throw new BadRequestException("The file could not be read. Please use the template and save it as .xlsx");
        }

        ItemImportResult result = new ItemImportResult();
        result.setTotalRows(total);
        result.getProblems().addAll(readProblems);
        result.setFailed(readProblems.size());

        if (restaurant) {
            runRestaurant(storeUuid, lines, result, user);
        } else {
            runShop(storeUuid, lines, result, user);
        }
        result.getProblems().sort(Comparator.comparingInt(ItemImportResult.RowMessage::getRow));
        return result;
    }

    private int readSheet(Sheet sheet, List<Col> cols, boolean restaurant, List<Line> out, List<ItemImportResult.RowMessage> problems) {
        // find the header row (first row within the top 5 that has a "name" and a "price" column)
        DataFormatter fmt = new DataFormatter(Locale.ENGLISH);
        int headerRow = -1;
        Map<String, Integer> index = new HashMap<>();
        for (int r = 0; r <= Math.min(5, sheet.getLastRowNum()); r++) {
            Row row = sheet.getRow(r);
            if (row == null) continue;
            Map<String, Integer> found = new HashMap<>();
            for (Cell c : row) {
                String key = norm(fmt.formatCellValue(c));
                if (!key.isEmpty()) {
                    for (Col col : cols) {
                        if (norm(col.title()).equals(key) || Arrays.asList(col.aliases()).contains(key)) {
                            found.putIfAbsent(norm(col.title()), c.getColumnIndex());
                        }
                    }
                }
            }
            if (found.containsKey(norm(cols.get(0).title())) && found.containsKey(norm("Price *"))) {
                headerRow = r;
                index = found;
                break;
            }
        }
        if (headerRow < 0) {
            throw new BadRequestException("The first row must contain the template headings (Name, Category, Price ...). Download the template and use it.");
        }
        int total = 0;
        int last = Math.min(sheet.getLastRowNum(), headerRow + MAX_ROWS + 5);
        for (int r = headerRow + 1; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            if (row == null || isBlank(row, fmt)) continue;
            // the grey "note" row of the template
            if (r == headerRow + 1 && looksLikeNoteRow(row, index, fmt)) continue;
            total++;
            if (total > MAX_ROWS) {
                problems.add(new ItemImportResult.RowMessage(r + 1, "", "FAILED", "Too many rows: only the first " + MAX_ROWS + " rows are read"));
                break;
            }
            Line l = new Line();
            l.rowNumber = r + 1;
            try {
                l.nameEn = text(row, index, "Name (EN) *", fmt);
                l.nameFr = text(row, index, "Name (FR)", fmt);
                l.category = text(row, index, "Category *", fmt);
                l.subCategory = text(row, index, "Sub category", fmt);
                l.descEn = text(row, index, "Description (EN)", fmt);
                l.descFr = text(row, index, "Description (FR)", fmt);
                l.price = number(row, index, "Price *", fmt);
                l.discount = number(row, index, "Discount price", fmt);
                l.tags = text(row, index, "Search tags", fmt);
                l.available = yesNo(row, index, "Available", fmt);
                l.featured = yesNo(row, index, "Featured", fmt);
                l.imageUrl = text(row, index, "Image URL", fmt);
                l.itemCode = text(row, index, "Item code", fmt);
                BigDecimal order = number(row, index, "Display order", fmt);
                l.displayOrder = order == null ? null : order.intValue();
                if (restaurant) {
                    String ft = text(row, index, "Food type", fmt);
                    l.foodType = foodType(ft);
                    l.serving = text(row, index, "Serving size", fmt);
                    BigDecimal prep = number(row, index, "Preparation minutes", fmt);
                    l.prepMinutes = prep == null ? null : prep.intValue();
                } else {
                    BigDecimal st = number(row, index, "Stock", fmt);
                    l.stock = st == null ? null : st.intValue();
                    l.unit = text(row, index, "Unit", fmt);
                    l.brand = text(row, index, "Brand", fmt);
                    l.sku = text(row, index, "SKU", fmt);
                    l.weight = number(row, index, "Weight (kg)", fmt);
                }
                out.add(l);
            } catch (IllegalArgumentException e) {
                problems.add(new ItemImportResult.RowMessage(l.rowNumber, text(row, index, "Name (EN) *", fmt), "FAILED", e.getMessage()));
            }
        }
        return total;
    }

    // ------------------------------------------------------------------ shops

    private void runShop(String shopUuid, List<Line> lines, ItemImportResult result, SystemUser user) {
        ShopMaster shop = shopRepository.findByUuidAndDeletedFalse(shopUuid)
                .orElseThrow(() -> new ResourceNotFoundException("shop.notfound"));
        Map<String, ShopCategory> cats = new HashMap<>();
        shopCategories.findByShop_RecordIdAndDeletedFalse(shop.getRecordId()).forEach(c -> cats.putIfAbsent(key(c.getNameEn()), c));
        Map<String, ShopSubCategory> subs = new HashMap<>();
        shopSubCategories.findByShop_RecordIdAndDeletedFalse(shop.getRecordId())
                .forEach(s -> subs.putIfAbsent(s.getCategory().getRecordId() + "|" + key(s.getNameEn()), s));
        Set<String> existing = new HashSet<>();
        shopItems.findByShop_RecordIdAndDeletedFalse(shop.getRecordId())
                .forEach(i -> existing.add(i.getCategory().getRecordId() + "|" + key(i.getNameEn())));

        for (Line l : lines) {
            try {
                String problem = requiredProblem(l);
                if (problem != null) { fail(result, l, problem); continue; }
                ShopCategory cat = cats.get(key(l.category));
                if (cat == null) {
                    cat = new ShopCategory();
                    cat.setShop(shop);
                    cat.setNameEn(l.category);
                    cat.setNameFr(l.category);
                    cat.setCreatedBy(user.getRecordId());
                    cat.setModifiedBy(user.getRecordId());
                    cat = shopCategories.save(cat);
                    cats.put(key(l.category), cat);
                    result.setCategoriesCreated(result.getCategoriesCreated() + 1);
                }
                ShopSubCategory sub = null;
                if (l.subCategory != null) {
                    String sk = cat.getRecordId() + "|" + key(l.subCategory);
                    sub = subs.get(sk);
                    if (sub == null) {
                        sub = new ShopSubCategory();
                        sub.setShop(shop);
                        sub.setCategory(cat);
                        sub.setNameEn(l.subCategory);
                        sub.setNameFr(l.subCategory);
                        sub.setCreatedBy(user.getRecordId());
                        sub.setModifiedBy(user.getRecordId());
                        sub = shopSubCategories.save(sub);
                        subs.put(sk, sub);
                        result.setSubCategoriesCreated(result.getSubCategoriesCreated() + 1);
                    }
                }
                String itemKey = cat.getRecordId() + "|" + key(l.nameEn);
                if (existing.contains(itemKey)) { skip(result, l, "Already exists in category \"" + l.category + "\""); continue; }

                ShopItemDTO.SaveOrUpdate dto = new ShopItemDTO.SaveOrUpdate();
                dto.setShopUuid(shop.getUuid());
                dto.setCategoryUuid(cat.getUuid());
                dto.setSubCategoryUuid(sub == null ? null : sub.getUuid());
                dto.setNameEn(l.nameEn);
                dto.setNameFr(l.nameFr);
                dto.setDescriptionEn(l.descEn);
                dto.setDescriptionFr(l.descFr);
                dto.setPrice(l.price);
                dto.setDiscountPrice(l.discount);
                dto.setStockQuantity(l.stock == null ? 0 : l.stock);
                dto.setUnit(l.unit);
                dto.setBrand(l.brand);
                dto.setSku(l.sku);
                dto.setWeightKg(l.weight);
                dto.setSearchTags(l.tags);
                dto.setImageUrl(l.imageUrl);
                dto.setItemCode(l.itemCode);
                dto.setAvailable(l.available == null || l.available);
                dto.setFeatured(l.featured != null && l.featured);
                dto.setDisplayOrder(l.displayOrder == null ? 0 : l.displayOrder);
                String invalid = firstViolation(dto);
                if (invalid != null) { fail(result, l, invalid); continue; }
                shopItemService.save(dto, user);
                existing.add(itemKey);
                result.setCreated(result.getCreated() + 1);
            } catch (Exception e) {
                fail(result, l, messageOf(e));
            }
        }
    }

    // ------------------------------------------------------------ restaurants

    private void runRestaurant(String restaurantUuid, List<Line> lines, ItemImportResult result, SystemUser user) {
        RestaurantMaster restaurant = restaurantRepository.findByUuidAndDeletedFalse(restaurantUuid)
                .orElseThrow(() -> new ResourceNotFoundException("restaurant.notfound"));
        Map<String, RestaurantCategory> cats = new HashMap<>();
        restaurantCategories.findByRestaurant_RecordIdAndDeletedFalse(restaurant.getRecordId()).forEach(c -> cats.putIfAbsent(key(c.getNameEn()), c));
        Map<String, RestaurantSubCategory> subs = new HashMap<>();
        restaurantSubCategories.findByRestaurant_RecordIdAndDeletedFalse(restaurant.getRecordId())
                .forEach(s -> subs.putIfAbsent(s.getCategory().getRecordId() + "|" + key(s.getNameEn()), s));
        Set<String> existing = new HashSet<>();
        restaurantItems.findByRestaurant_RecordIdAndDeletedFalse(restaurant.getRecordId())
                .forEach(i -> existing.add(i.getCategory().getRecordId() + "|" + key(i.getNameEn())));

        for (Line l : lines) {
            try {
                String problem = requiredProblem(l);
                if (problem != null) { fail(result, l, problem); continue; }
                RestaurantCategory cat = cats.get(key(l.category));
                if (cat == null) {
                    cat = new RestaurantCategory();
                    cat.setRestaurant(restaurant);
                    cat.setNameEn(l.category);
                    cat.setNameFr(l.category);
                    cat.setCreatedBy(user.getRecordId());
                    cat.setModifiedBy(user.getRecordId());
                    cat = restaurantCategories.save(cat);
                    cats.put(key(l.category), cat);
                    result.setCategoriesCreated(result.getCategoriesCreated() + 1);
                }
                RestaurantSubCategory sub = null;
                if (l.subCategory != null) {
                    String sk = cat.getRecordId() + "|" + key(l.subCategory);
                    sub = subs.get(sk);
                    if (sub == null) {
                        sub = new RestaurantSubCategory();
                        sub.setRestaurant(restaurant);
                        sub.setCategory(cat);
                        sub.setNameEn(l.subCategory);
                        sub.setNameFr(l.subCategory);
                        sub.setCreatedBy(user.getRecordId());
                        sub.setModifiedBy(user.getRecordId());
                        sub = restaurantSubCategories.save(sub);
                        subs.put(sk, sub);
                        result.setSubCategoriesCreated(result.getSubCategoriesCreated() + 1);
                    }
                }
                String itemKey = cat.getRecordId() + "|" + key(l.nameEn);
                if (existing.contains(itemKey)) { skip(result, l, "Already exists in category \"" + l.category + "\""); continue; }

                RestaurantItemDTO.SaveOrUpdate dto = new RestaurantItemDTO.SaveOrUpdate();
                dto.setRestaurantUuid(restaurant.getUuid());
                dto.setCategoryUuid(cat.getUuid());
                dto.setSubCategoryUuid(sub == null ? null : sub.getUuid());
                dto.setNameEn(l.nameEn);
                dto.setNameFr(l.nameFr);
                dto.setDescriptionEn(l.descEn);
                dto.setDescriptionFr(l.descFr);
                dto.setPrice(l.price);
                dto.setDiscountPrice(l.discount);
                dto.setFoodType(l.foodType);
                dto.setServingSize(l.serving);
                dto.setPreparationMinutes(l.prepMinutes);
                dto.setSearchTags(l.tags);
                dto.setImageUrl(l.imageUrl);
                dto.setItemCode(l.itemCode);
                dto.setAvailable(l.available == null || l.available);
                dto.setFeatured(l.featured != null && l.featured);
                dto.setDisplayOrder(l.displayOrder == null ? 0 : l.displayOrder);
                String invalid = firstViolation(dto);
                if (invalid != null) { fail(result, l, invalid); continue; }
                restaurantItemService.save(dto, user);
                existing.add(itemKey);
                result.setCreated(result.getCreated() + 1);
            } catch (Exception e) {
                fail(result, l, messageOf(e));
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    private <T> String firstViolation(T dto) {
        Set<ConstraintViolation<T>> v = validator.validate(dto);
        if (v.isEmpty()) return null;
        ConstraintViolation<T> first = v.stream().min(Comparator.comparing(x -> x.getPropertyPath().toString())).orElseThrow();
        return humanize(first.getPropertyPath().toString()) + " " + first.getMessage();
    }

    private static String requiredProblem(Line l) {
        if (l.nameEn == null) return "Name (EN) is empty";
        if (l.category == null) return "Category is empty";
        if (l.price == null) return "Price is empty";
        if (l.price.signum() < 0) return "Price cannot be negative";
        if (l.discount != null && (l.discount.signum() < 0 || l.discount.compareTo(l.price) > 0)) {
            return "Discount price must be between 0 and the price";
        }
        return null;
    }

    private static void fail(ItemImportResult r, Line l, String why) {
        r.setFailed(r.getFailed() + 1);
        r.getProblems().add(new ItemImportResult.RowMessage(l.rowNumber, l.nameEn == null ? "" : l.nameEn, "FAILED", why));
    }

    private static void skip(ItemImportResult r, Line l, String why) {
        r.setSkipped(r.getSkipped() + 1);
        r.getProblems().add(new ItemImportResult.RowMessage(l.rowNumber, l.nameEn == null ? "" : l.nameEn, "SKIPPED", why));
    }

    private static String messageOf(Exception e) {
        String m = e.getMessage();
        return m == null || m.isBlank() ? "Could not be saved" : m;
    }

    private static String humanize(String field) {
        String spaced = field.replaceAll("([a-z0-9])([A-Z])", "$1 $2").toLowerCase(Locale.ROOT);
        return spaced.isEmpty() ? field : Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }

    private static String key(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static boolean isBlank(Row row, DataFormatter fmt) {
        for (Cell c : row) {
            if (!fmt.formatCellValue(c).trim().isEmpty()) return false;
        }
        return true;
    }

    /** The second template row holds grey hints ("Number, e.g. 2500"): it is not data. */
    private static boolean looksLikeNoteRow(Row row, Map<String, Integer> index, DataFormatter fmt) {
        Integer pc = index.get(norm("Price *"));
        if (pc == null) return false;
        Cell c = row.getCell(pc);
        if (c == null) return false;
        String t = fmt.formatCellValue(c).trim().toLowerCase(Locale.ROOT);
        return t.startsWith("number");
    }

    private static String text(Row row, Map<String, Integer> index, String title, DataFormatter fmt) {
        Integer i = index.get(norm(title));
        if (i == null) return null;
        Cell c = row.getCell(i);
        if (c == null) return null;
        String t;
        if (c.getCellType() == CellType.NUMERIC && !DateUtil.isCellDateFormatted(c)) {
            double d = c.getNumericCellValue();
            t = d == Math.rint(d) ? String.valueOf((long) d) : BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();
        } else {
            t = fmt.formatCellValue(c);
        }
        t = t == null ? "" : t.trim();
        return t.isEmpty() ? null : t;
    }

    private static BigDecimal number(Row row, Map<String, Integer> index, String title, DataFormatter fmt) {
        Integer i = index.get(norm(title));
        if (i == null) return null;
        Cell c = row.getCell(i);
        if (c == null) return null;
        if (c.getCellType() == CellType.NUMERIC) return BigDecimal.valueOf(c.getNumericCellValue());
        if (c.getCellType() == CellType.FORMULA) {
            try { return BigDecimal.valueOf(c.getNumericCellValue()); } catch (Exception ignored) { /* fall through to text */ }
        }
        String t = fmt.formatCellValue(c).trim();
        if (t.isEmpty()) return null;
        t = t.replace(",", "").replace(" ", "").replace(" ", "").replaceAll("(?i)xaf|fcfa|cfa", "");
        try {
            return new BigDecimal(t);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(title.replace(" *", "") + " \"" + fmt.formatCellValue(c).trim() + "\" is not a number");
        }
    }

    private static Boolean yesNo(Row row, Map<String, Integer> index, String title, DataFormatter fmt) {
        String t = text(row, index, title, fmt);
        if (t == null) return null;
        String k = t.toLowerCase(Locale.ROOT);
        if (Set.of("yes", "y", "true", "1", "oui").contains(k)) return true;
        if (Set.of("no", "n", "false", "0", "non").contains(k)) return false;
        throw new IllegalArgumentException(title + " must be Yes or No");
    }

    private static FoodType foodType(String t) {
        if (t == null) return null;
        String k = t.trim().toUpperCase(Locale.ROOT).replace("-", "_").replace(" ", "_");
        switch (k) {
            case "VEG": case "VEGETARIAN": case "V": return FoodType.VEG;
            case "NON_VEG": case "NONVEG": case "N": return FoodType.NON_VEG;
            case "EGG": return FoodType.EGG;
            case "BOTH": return FoodType.BOTH;
            default: throw new IllegalArgumentException("Food type must be VEG, NON_VEG, EGG or BOTH");
        }
    }
}
