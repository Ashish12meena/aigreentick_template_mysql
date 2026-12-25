package com.apargo.services.template.infrastructure.file;

import java.util.regex.Pattern;

/**
 * The CSV rules of every download, the same as in messaging and contact.
 *
 * <p>Files are UTF-8 with a byte-order mark, because Excel reads UTF-8 only with one; without it,
 * Hindi and emoji turn into mojibake. Rows end with CRLF (RFC 4180).
 *
 * <p>A cell that a spreadsheet would run as a formula ({@code = + - @}, tab, carriage return) gets a
 * leading quote, so text a customer or a user typed cannot become a formula in someone's Excel.
 * A plain number such as {@code +919876543210} is left alone: it cannot be a harmful formula, and the
 * quote would spoil every phone number.
 */
public final class CsvCells {

    public static final char BOM = '﻿';
    public static final String ROW_END = "\r\n";

    private static final Pattern PLAIN_NUMBER = Pattern.compile("[+-]?[0-9][0-9 ]*");

    private CsvCells() {
    }

    /** RFC 4180 quoting, plus the formula guard described on the class. Null is an empty cell. */
    public static String cell(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String text = value;
        char first = text.charAt(0);
        boolean formula = first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r';
        if (formula && !PLAIN_NUMBER.matcher(text).matches()) {
            text = "'" + text;
        }
        boolean quote = text.indexOf(',') >= 0 || text.indexOf('"') >= 0
                || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0;
        return quote ? "\"" + text.replace("\"", "\"\"") + "\"" : text;
    }
}
