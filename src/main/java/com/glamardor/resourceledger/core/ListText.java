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
 *     first column, the total in the second and what is missing in the third.</li>
 * <li>Litematica's CSV export: {@code "Name",total,missing,available}.</li>
 * <li>A list typed or pasted by hand: one thing per line, the name and then the amount –
 *     {@code Камень 94}, {@code Камень: 94}, {@code Камень x94}, {@code minecraft:stone 94}. Anything
 *     in brackets at the end is ignored, so a list with stacks written out can be pasted back.</li>
 * </ul>
 *
 * <p>Litematica's exports can be read by the total or by what is still missing from the build;
 * a hand-typed list has the one number either way.
 *
 * <p>Names are left as written; turning them into items is the game's business, it knows the
 * languages.
 */
public final class ListText {

	public record Entry(String name, long count) {
	}

	private static final Pattern CSV = Pattern.compile("^\\s*\"((?:[^\"]|\"\")*)\"\\s*[,;]\\s*(\\d+)(?:\\s*[,;]\\s*(\\d+))?");
	private static final Pattern TRAILING_BRACKETS = Pattern.compile("\\s*[(\\[][^()\\[\\]]*[)\\]]\\s*$");
	private static final Pattern NAME_THEN_COUNT =
			Pattern.compile("^(.+?)(?:\\s*[:=\\-–]\\s*|\\s+[x×*]\\s*|\\s+)(\\d+)\\s*(?:шт\\.?|pcs\\.?)?$", Pattern.CASE_INSENSITIVE);
	private static final Pattern COUNT_THEN_NAME =
			Pattern.compile("^(\\d+)(?:\\s*[x×*]\\s+|\\s+)(.+)$", Pattern.CASE_INSENSITIVE);

	private ListText() {
	}

	/** Every entry found, with repeats added together, in the order they first appear. */
	public static List<Entry> parse(String text) {
		return parse(text, false);
	}

	/** The same, with Litematica's exports read by their "missing" column when {@code missing} is set. */
	public static List<Entry> parse(String text, boolean missing) {
		Map<String, Long> merged = new LinkedHashMap<>();
		for (String raw : text.split("\\R")) {
			Entry entry = line(raw, missing);
			if (entry != null && entry.count() > 0) {
				merged.merge(entry.name(), entry.count(), Long::sum);
			}
		}
		List<Entry> out = new ArrayList<>();
		merged.forEach((name, count) -> out.add(new Entry(name, count)));
		return out;
	}

	static Entry line(String raw, boolean missing) {
		String line = raw.strip();
		if (line.isEmpty() || line.startsWith("+") || line.startsWith("//") || line.startsWith("#")) {
			return null;
		}
		if (line.startsWith("|")) {
			String[] cells = line.split("\\|");
			// "", name, total, missing, available
			int column = missing ? 3 : 2;
			if (cells.length > column) {
				String name = cells[1].strip();
				String count = cells[column].strip();
				if (!name.isEmpty() && count.matches("\\d+")) {
					return new Entry(name, Long.parseLong(count));
				}
			}
			return null;
		}
		Matcher csv = CSV.matcher(line);
		if (csv.find()) {
			String count = missing && csv.group(3) != null ? csv.group(3) : csv.group(2);
			return new Entry(csv.group(1).replace("\"\"", "\"").strip(), Long.parseLong(count));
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
