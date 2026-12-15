package com.bt.fretchain.primary.importer;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/** What an Excel upload of items / dishes did, row by row. */
@Getter
@Setter
public class ItemImportResult {

    private int totalRows;
    private int created;
    private int skipped;
    private int failed;
    private int categoriesCreated;
    private int subCategoriesCreated;
    /** Rows that were not saved, with the reason (row numbers are the ones shown in Excel). */
    private List<RowMessage> problems = new ArrayList<>();

    @Getter
    @Setter
    public static class RowMessage {
        private int row;
        private String name;
        private String status;   // SKIPPED or FAILED
        private String message;

        public RowMessage(int row, String name, String status, String message) {
            this.row = row;
            this.name = name;
            this.status = status;
            this.message = message;
        }
    }
}
