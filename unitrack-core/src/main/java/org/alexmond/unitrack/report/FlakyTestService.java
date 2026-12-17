package org.alexmond.unitrack.report;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import org.alexmond.unitrack.config.FlakyProperties;
import org.alexmond.unitrack.domain.FlakyStatus;
import org.alexmond.unitrack.domain.FlakyTest;
import org.alexmond.unitrack.domain.Project;
import org.alexmond.unitrack.repository.FlakyTestRepository;
import org.alexmond.unitrack.repository.ProjectRepository;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Detects flaky tests and tracks their quarantine state. */
@Service
@RequiredArgsConstructor
public class FlakyTestService {

	private final FlakyTestRepository flakyTests;

	private final ProjectRepository projects;

	private final FlakyProperties props;

	/**
	 * Live-detected flaky tests for a project, merged with any stored quarantine state.
	 */
	@Transactional(readOnly = true)
	public List<FlakyTestView> listFlaky(Long projectId) {
		Map<String, FlakyTest> stored = new HashMap<>();
		for (FlakyTest ft : flakyTests.findByProjectId(projectId)) {
			stored.put(key(ft.getClassName(), ft.getName()), ft);
		}
		return flakyTests.findFlakyStats(projectId).stream().map((stat) -> toView(stat, stored)).toList();
	}

	/**
	 * Count of live-detected flaky tests for a project — runs only the detection query,
	 * without loading stored quarantine rows or building views (for the health board).
	 */
	@Transactional(readOnly = true)
	public long flakyCount(Long projectId) {
		return flakyTests.findFlakyStats(projectId).size();
	}

	/**
	 * Flaky-test counts for every project in one query — the board's batch fetch (avoids
	 * running the detection query once per project). Projects with no flaky tests map to
	 * 0 via the caller. Only runs within {@code unitrack.flaky.board-window-days} are
	 * scanned (all history when that is zero or negative), so a project's board count can
	 * be lower than the all-time figure on its flaky-tests page.
	 */
	@Transactional(readOnly = true)
	public Map<Long, Long> flakyCountsByProject() {
		Map<Long, Long> counts = new HashMap<>();
		flakyTests.flakyCountsPerProject(boardSince()).forEach((c) -> counts.put(c.getProjectId(), c.getCnt()));
		return counts;
	}

	private LocalDateTime boardSince() {
		int days = this.props.getBoardWindowDays();
		Instant since = (days > 0) ? Instant.now().minus(Duration.ofDays(days)) : Instant.EPOCH;
		return LocalDateTime.ofInstant(since, ZoneOffset.UTC);
	}

	private FlakyTestView toView(FlakyStat stat, Map<String, FlakyTest> stored) {
		FlakyTest ft = stored.get(key(stat.getClassName(), stat.getName()));
		FlakyStatus status = (ft != null) ? ft.getStatus() : FlakyStatus.ACTIVE;
		String note = (ft != null) ? ft.getNote() : null;
		double rate = (stat.getTotalResults() == 0) ? 0.0 : (stat.getFailures() * 100.0) / stat.getTotalResults();
		LocalDateTime last = stat.getLastFailureAt();
		return new FlakyTestView(stat.getClassName(), stat.getName(), stat.getFlakyCommits(), stat.getTotalResults(),
				stat.getFailures(), rate, (last != null) ? last.toInstant(ZoneOffset.UTC) : null, status, note);
	}

	/** Sets the quarantine/resolution state for a test, creating the record if needed. */
	// Quarantine state feeds the gate's new-failure rule, so changing it invalidates the
	// cached
	// gate/regression results (keyed by run id, so clear wholesale — #280).
	@Transactional
	@CacheEvict(value = { "gate", "gateForRun", "regression" }, allEntries = true)
	public FlakyTest setStatus(Long projectId, String className, String name, FlakyStatus status, String note) {
		FlakyTest ft = flakyTests.findOne(projectId, className, name).orElseGet(() -> {
			Project project = projects.findById(projectId)
				.orElseThrow(() -> new IllegalArgumentException("Unknown project " + projectId));
			return new FlakyTest(project, className, name);
		});
		ft.update(status, note);
		return flakyTests.save(ft);
	}

	private static String key(String className, String name) {
		return ((className != null) ? className : "") + " " + name;
	}

}
