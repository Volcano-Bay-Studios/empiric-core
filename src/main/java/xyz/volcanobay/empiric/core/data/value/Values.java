package xyz.volcanobay.empiric.core.data.value;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.math.BigDecimal;
import java.math.BigInteger;

final class Values {

    private Values() {
    }

    static boolean isInteger(DataNode node) {
        Object raw = node.rawValue();
        if (node.kind() != DataNode.Kind.NUMBER) {
            return false;
        }
        if (raw instanceof Long || raw instanceof Integer || raw instanceof Short || raw instanceof Byte || raw instanceof BigInteger) {
            return true;
        }
        if (raw instanceof Double || raw instanceof Float || raw instanceof BigDecimal) {
            return false;
        }
        return String.valueOf(raw).matches("-?\\d+");
    }

    static boolean isOpen(DataNode node) {
        return node == null || node.isNull();
    }

    static int parseInt(String text) {
        String clean = text.trim().replace("_", "");
        try {
            return Integer.parseInt(clean);
        } catch (NumberFormatException e) {
            throw new DataException("Expected a whole number but found \"" + text + "\"");
        }
    }

    static double parseDouble(String text) {
        String clean = text.trim().replace("_", "");
        try {
            return Double.parseDouble(clean);
        } catch (NumberFormatException e) {
            throw new DataException("Expected a number but found \"" + text + "\"");
        }
    }

    static int intOf(DataNode node) {
        if (node.kind() == DataNode.Kind.STRING) {
            return parseInt(node.asString());
        }
        double value = node.asNumber().doubleValue();
        if (value != Math.rint(value) || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new DataException("Expected a whole number but found " + node);
        }
        return (int) value;
    }
}
