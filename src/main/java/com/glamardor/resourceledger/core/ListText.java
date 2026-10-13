package com.glamardor.resourceledger.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a material list out of text, whatever shape it came in.
 *
 * <ul>
 * <li>Litematica's text export: a table drawn with {@code |} and {@code +---+}, the name in the
 *     first column and the total in the second.</li>
 * <li>Litematica's CSV export: {@code "Name",total,missing,available}.</li>
 * <li>A list typed or pasted by hand: one thing per line, the name and then the amount –
 *     {@code Камень 94}, {@code Камень: 94}, {@code Камень x94}, {@code minecraft:stone 94}. Anything
 *     in brackets at the end is ignored, so a list with stacks written out can be pasted back.</li>
 * </ul>
 *
 * <p>Names are left as written; turning them into items is the game's business, it knows the
 * languages.
 */
public final class ListText {

	public record Entry(String name, long count) {
	}

	private static final Pattern CSV = Pattern.compile("^\\s*\"((?:[^\"]|\"\")*)\"\\s*[,;]\\s*(\\d+)");
	private static final Pattern TRAILING_BRACKETS = Pattern.compile("\\s*[(\\[][^()\\[\\]]*[)\\]]\\s*$");
	private static final Pattern NAME_THEN_COUNT =
			Pattern.compile("^(.+?)(?:\\s*[:=\\-–]\\s*|\\s+[x×*]\\s*|\\s+)(\\d+)\\s*(?:шт\\.?|pcs\\.?)?$", Pattern.CASE_INSENSITIVE);
	private static final Pattern COUNT_THEN_NAME =
			Pattern.compile("^(\\d+)(?:\\s*[x×*]\\s+|\\s+)(.+)$", Pattern.CASE_INSENSITIVE);

	private ListText() {
	}

	/** Every entry found, with repeats added together, in the order they first appear. */
	public static List<Entry> parse(String text) {
		Map<String, Long> merged = new LinkedHashMap<>();
		for (String raw : text.split("\\R")) {
			Entry entry = line(raw);
			if (entry != null && entry.count() > 0) {
				merged.merge(entry.name(), entry.count(), Long::sum);
			}
		}
		List<Entry> out = new ArrayList<>();
		merged.forEach((name, count) -> out.add(new Entry(name, count)));
		return out;
	}

	static Entry line(String raw) {
		String line = raw.strip();
		if (line.isEmpty() || line.startsWith("+") || line.startsWith("//") || line.startsWith("#")) {
			return null;
		}
		if (line.startsWith("|")) {
			String[] cells = line.split("\\|");
			// "", name, total, missing, available
			if (cells.length >= 3) {
				String name = cells[1].strip();
				String total = cells[2].strip();
				if (!name.isEmpty() && total.matches("\\d+")) {
					return new Entry(name, Long.parseLong(total));
				}
			}
			return null;
		}
		Matcher csv = CSV.matcher(line);
		if (csv.find()) {
			return new Entry(csv.group(1).replace("\"\"", "\"").strip(), Long.parseLong(csv.group(2)));
		}
		String plain = line;
		Matcher brackets = TRAILING_BRACKETS.matcher(plain);
		while (brackets.find()) {
			plain = plain.substring(0, brackets.start());
			brackets = TRAILING_BRACKETS.matcher(plain);
		}
		plain = plain.strip();
		if (plain.contains("\t")) {
			String[] cells = plain.split("\t");
			if (cells.length >= 2 && cells[1].strip().matches("\\d+")) {
				return new Entry(cells[0].strip(), Long.parseLong(cells[1].strip()));
			}
		}
		Matcher after = NAME_THEN_COUNT.matcher(plain);
		if (after.matches()) {
			String digits = after.group(2).replaceAll("\\s", "");
			if (!digits.isEmpty() && digits.length() < 12) {
				return new Entry(after.group(1).strip(), Long.parseLong(digits));
			}
		}
		Matcher before = COUNT_THEN_NAME.matcher(plain);
		if (before.matches() && before.group(1).length() < 12) {
			return new Entry(before.group(2).strip(), Long.parseLong(before.group(1)));
		}
		return null;
	}

	/** Writes a list back in the hand-typed form, the one this mod keeps its lists in. */
	public static String write(Map<String, Long> list) {
		StringBuilder out = new StringBuilder();
		list.forEach((id, count) -> out.append(id).append(' ').append(count).append('\n'));
		return out.toString();
	}
}
