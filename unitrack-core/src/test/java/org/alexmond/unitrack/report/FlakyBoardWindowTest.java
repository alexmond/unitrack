package org.alexmond.unitrack.report;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.Supplier;

import org.alexmond.unitrack.ingest.IngestRequest;
import org.alexmond.unitrack.ingest.IngestService;
import org.alexmond.unitrack.repository.FlakyTestRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

/** The board's flaky count only scans runs created within the look-back window. */
@SpringBootTest
@Transactional
class FlakyBoardWindowTest {

	@Autowired
	private IngestService ingest;

	@Autowired
	private FlakyTestRepository flakyTests;

	@Autowired
	private FlakyTestService flaky;

	private void ingest(String commit, boolean fail) {
		String body = fail ? "><failure message=\"boom\" type=\"E\">t</failure></testcase>" : "/>";
		byte[] xml = ("<?xml version=\"1.0\"?><testsuite name=\"G\" tests=\"1\" failures=\"" + (fail ? 1 : 0)
				+ "\" errors=\"0\" skipped=\"0\" time=\"1\"><testcase name=\"a\" classname=\"G\" time=\"1\"" + body
				+ "</testsuite>")
			.getBytes(StandardCharsets.UTF_8);
		List<Supplier<InputStream>> junit = List.of(() -> new ByteArrayInputStream(xml));
		this.ingest.ingest(new IngestRequest("flaky-window", "https://github.com/acme/fw", "main", "default", commit,
				null, null, null), junit, List.of());
	}

	@Test
	void countsOnlyRunsInsideTheWindow() {
		// Same commit, one pass and one fail -> flaky.
		ingest("c1", false);
		ingest("c1", true);
		LocalDateTime epoch = LocalDateTime.ofEpochSecond(0, 0, ZoneOffset.UTC);
		LocalDateTime past = LocalDateTime.now(ZoneOffset.UTC).minusDays(1);
		LocalDateTime future = LocalDateTime.now(ZoneOffset.UTC).plusDays(1);
		assertThat(this.flakyTests.flakyCountsPerProject(epoch)).hasSize(1);
		assertThat(this.flakyTests.flakyCountsPerProject(past)).hasSize(1);
		assertThat(this.flakyTests.flakyCountsPerProject(future)).isEmpty();
		// Default 30-day window includes just-created runs.
		assertThat(this.flaky.flakyCountsByProject().values()).containsExactly(1L);
	}

}
