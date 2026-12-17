package org.alexmond.unitrack.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Flaky-test detection tuning, bound from {@code unitrack.flaky.*}.
 */
@Component
@ConfigurationProperties(prefix = "unitrack.flaky")
@Getter
@Setter
public class FlakyProperties {

	/**
	 * Look-back window (days, by {@code test_run.created_at}) for the health board's
	 * per-project flaky counts. The board query scans every test result in the window, so
	 * an unbounded window gets slow on large installs. Zero or negative disables the
	 * window (the full history is scanned).
	 */
	private int boardWindowDays = 30;

}
