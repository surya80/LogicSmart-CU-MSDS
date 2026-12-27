import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.*;
import org.w3c.dom.*;

/**
 * Small, read-only OOXML adapter for tabular first worksheets; no formula
 * evaluation.
 */
final class Xlsx {
    private static final String NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";

    private Xlsx() {
    }

    static Document xml(ZipFile z, String name) throws Exception {
        ZipEntry e = z.getEntry(name);
        if (e == null)
            throw new IllegalArgumentException("Missing XLSX entry: " + name);
        if (e.getSize() < 0 || e.getSize() > 25_000_000)
            throw new IllegalArgumentException("XLSX entry too large: " + name);
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        try (var input = z.getInputStream(e)) {
            return factory.newDocumentBuilder().parse(input);
        }
    }

    static String texts(Element element) {
        var items = element.getElementsByTagNameNS(NS, "t");
        var b = new StringBuilder();
        for (int i = 0; i < items.getLength(); i++)
            b.append(items.item(i).getTextContent());
        return b.toString();
    }

    static String value(Element e, String tag) {
        var a = e.getElementsByTagNameNS(NS, tag);
        return a.getLength() == 0 ? "" : a.item(0).getTextContent();
    }

    static int col(String ref) {
        int n = 0;
        for (int i = 0; i < ref.length() && Character.isLetter(ref.charAt(i)); i++)
            n = n * 26 + Character.toUpperCase(ref.charAt(i)) - 'A' + 1;
        return n - 1;
    }

    static List<String[]> read(Path path, int width) throws IOException {
        try (var z = new ZipFile(path.toFile())) {
            var strings = new ArrayList<String>();
            if (z.getEntry("xl/sharedStrings.xml") != null) {
                var items = xml(z, "xl/sharedStrings.xml").getElementsByTagNameNS(NS, "si");
                for (int i = 0; i < items.getLength(); i++)
                    strings.add(texts((Element) items.item(i)));
            }
            var sheets = xml(z, "xl/workbook.xml").getElementsByTagNameNS(NS, "sheet");
            if (sheets.getLength() == 0)
                throw new IllegalArgumentException("No sheets");
            String id = ((Element) sheets.item(0))
                    .getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id");
            var relations = xml(z, "xl/_rels/workbook.xml.rels").getElementsByTagNameNS(
                    "http://schemas.openxmlformats.org/package/2006/relationships", "Relationship");
            String target = null;
            for (int i = 0; i < relations.getLength(); i++) {
                var rel = (Element) relations.item(i);
                if (rel.getAttribute("Id").equals(id)) {
                    target = rel.getAttribute("Target");
                    break;
                }
            }
            if (target == null)
                throw new IllegalArgumentException("Missing worksheet relationship");
            String sheet = target.startsWith("/") ? target.substring(1)
                    : Path.of("xl", target).normalize().toString().replace('\\', '/');
            if (!sheet.startsWith("xl/worksheets/"))
                throw new IllegalArgumentException("Unsupported worksheet location");
            var rows = xml(z, sheet).getElementsByTagNameNS(NS, "row");
            if (rows.getLength() > 10001)
                throw new IllegalArgumentException("Maximum 10,000 records");
            var out = new ArrayList<String[]>();
            for (int i = 0; i < rows.getLength(); i++) {
                var row = (Element) rows.item(i);
                var cells = row.getElementsByTagNameNS(NS, "c");
                var fields = new String[width];
                Arrays.fill(fields, "");
                boolean nonempty = false;
                for (int j = 0; j < cells.getLength(); j++) {
                    var c = (Element) cells.item(j);
                    int k = col(c.getAttribute("r"));
                    String type = c.getAttribute("t"), v = value(c, "v");
                    if (type.equals("s"))
                        v = strings.get(Integer.parseInt(v));
                    else if (type.equals("inlineStr"))
                        v = texts(c);
                    else if (type.equals("e"))
                        throw new IllegalArgumentException("Spreadsheet error cell " + c.getAttribute("r"));
                    if (c.getElementsByTagNameNS(NS, "f").getLength() > 0)
                        throw new IllegalArgumentException("Formula input not supported: " + c.getAttribute("r"));
                    if (!v.isEmpty()) {
                        if (k < 0 || k >= width)
                            throw new IllegalArgumentException("Unexpected column in " + path.getFileName());
                        fields[k] = v;
                        nonempty = true;
                    }
                }
                if (nonempty)
                    out.add(fields);
            }
            if (out.isEmpty())
                throw new IllegalArgumentException("Empty spreadsheet");
            return out;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Cannot read " + path.getFileName() + ": " + e.getMessage(), e);
        }
    }
}
