package haven.chat;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * Per-channel chat-to-disk logger. Writes UTF-8 lines to
 * {@code chats/<character>/<yyyy-MM-dd>/<channel>.log}, one timestamped line per message,
 * rolling to a new file when the date changes.
 *
 * <p>Fail-safe by design: the first I/O error disables this channel's logging and is
 * swallowed, so {@link #append} can never throw and chat display can never be broken by
 * logging.
 */
public final class ChatLogger {
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

	private final String character;
	private final String channel;
	private Writer w;
	private String openDate;
	private boolean broken = false;

	public ChatLogger(String character, String channel) {
		this.character = sanitize(character);
		this.channel = sanitize(channel);
	}

	/** Append one chat line in its original (pre-translation) form. Never throws. */
	public synchronized void append(String text) {
		if (broken || (text == null))
			return;
		try {
			String date = LocalDate.now().toString(); // yyyy-MM-dd
			if ((w == null) || !date.equals(openDate)) {
				closeQuietly();
				File dir = new File(new File(new File("chats"), character), date);
				dir.mkdirs();
				w = new BufferedWriter(new OutputStreamWriter(
						new FileOutputStream(new File(dir, channel + ".log"), true), StandardCharsets.UTF_8));
				openDate = date;
			}
			w.write(formatLine(LocalTime.now(), text));
			w.write(System.lineSeparator());
			w.flush();
		} catch (Throwable t) {
			broken = true; // disable this channel; never disturb chat
			closeQuietly();
		}
	}

	public synchronized void close() {
		closeQuietly();
	}

	private void closeQuietly() {
		if (w != null) {
			try {
				w.close();
			} catch (Throwable t) {
				// ignore
			}
			w = null;
		}
	}

	/** Format one log line: {@code [HH:mm:ss] text}. Pure / testable. */
	static String formatLine(LocalTime time, String text) {
		return "[" + time.format(TIME) + "] " + text;
	}

	/**
	 * Reduce an arbitrary character/channel name to a safe path segment: ASCII letters,
	 * digits, '-' and '_' are kept; everything else (spaces, separators, dots, unicode)
	 * becomes '_'. Prevents path traversal and illegal filenames. Pure / testable.
	 */
	static String sanitize(String s) {
		if (s == null)
			return "unknown";
		StringBuilder b = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || (c == '-') || (c == '_'))
				b.append(c);
			else
				b.append('_');
		}
		String r = b.toString();
		return r.isEmpty() ? "unknown" : r;
	}
}
