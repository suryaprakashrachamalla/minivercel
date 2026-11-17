package com.minivercel.hosting;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.minivercel.config.AppProperties;
import com.minivercel.deployment.Deployment;
import com.minivercel.deployment.Domain;
import com.minivercel.deployment.DomainRepository;
import com.minivercel.deployment.DomainType;
import com.minivercel.deployment.HostRoute;
import com.minivercel.project.Project;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns the mapping from hostnames to deployments.
 *
 * <ul>
 * <li>Every deployment gets its own immutable hostname.</li>
 * <li>Each branch gets an alias, {@code <project>-git-<branch>}, that always serves the
 * newest ready deployment of that branch.</li>
 * <li>The project's production hostname, and any custom domains, serve whichever deployment
 * is in production.</li>
 * </ul>
 * Promoting or rolling back only repoints rows: no files move, and the switch is atomic.
 */
@Service
public class HostingService {

	private static final Logger log = LoggerFactory.getLogger(HostingService.class);

	private static final int MAX_LABEL = 63;

	private final DomainRepository domains;

	private final AppProperties properties;

	public HostingService(DomainRepository domains, AppProperties properties) {
		this.domains = domains;
		this.properties = properties;
	}

	/**
	 * Registers the deployment's own URL and moves its branch alias to it. Call inside the
	 * transaction that marks it READY.
	 */
	@Transactional
	public void publish(Project project, Deployment deployment) {
		String hostname = properties.hosting().hostnameFor(deployment.getUrlSlug());
		domains.save(new Domain(project, deployment, hostname, DomainType.DEPLOYMENT));
		updateBranchAlias(project, deployment);
	}

	private void updateBranchAlias(Project project, Deployment deployment) {
		Optional<Domain> alias = domains.findByProjectIdAndTypeAndBranch(project.getId(), DomainType.BRANCH,
				deployment.getBranch());
		if (alias.isPresent()) {
			// Two builds of a branch can finish out of order; an older one never takes the alias back.
			Deployment current = alias.get().getDeployment();
			if (current == null || !current.getQueuedAt().isAfter(deployment.getQueuedAt())) {
				alias.get().pointTo(deployment);
			}
			return;
		}
		String hostname = properties.hosting().hostnameFor(branchLabel(project.getSlug(), deployment.getBranch()));
		if (domains.existsByHostname(hostname)) {
			// Taken by another project's name; the deployment is still reachable at its own URL.
			log.info("Branch alias {} is already in use; skipping", hostname);
			return;
		}
		domains.save(Domain.branchAlias(project, deployment, hostname, deployment.getBranch()));
	}

	/** Points the production hostname and every custom domain at this deployment. */
	@Transactional
	public void promote(Project project, Deployment deployment) {
		Optional<Domain> production = domains.findByProjectIdAndType(project.getId(), DomainType.PRODUCTION);
		if (production.isPresent()) {
			production.get().pointTo(deployment);
		}
		else {
			String hostname = properties.hosting().hostnameFor(project.getSlug());
			domains.save(new Domain(project, deployment, hostname, DomainType.PRODUCTION));
		}
		domains.findCustomDomains(project.getId()).forEach(domain -> domain.pointTo(deployment));
		project.setProductionDeploymentId(deployment.getId());
	}

	/** Which artifact should answer a request for this Host header, if any. */
	@Transactional(readOnly = true)
	public Optional<String> resolveArtifact(String hostHeader) {
		return resolve(hostHeader).map(HostRoute::artifactKey);
	}

	/** Artifact, project and protection settings for a Host header. */
	@Transactional(readOnly = true)
	public Optional<HostRoute> resolve(String hostHeader) {
		String hostname = normalizeHost(hostHeader);
		return hostname == null ? Optional.empty() : domains.findRoute(hostname);
	}

	/** Public URLs currently serving this deployment, production first. */
	@Transactional(readOnly = true)
	public List<String> urlsServing(Deployment deployment) {
		return domains.findHostnamesByDeploymentId(deployment.getId())
			.stream()
			.map(this::urlForHostname)
			.toList();
	}

	public String urlForHostname(String hostname) {
		String base = "." + properties.hosting().baseDomain();
		if (hostname.endsWith(base)) {
			return properties.hosting().urlFor(hostname.substring(0, hostname.length() - base.length()));
		}
		// Custom domains are served on the standard port by whatever terminates TLS in front.
		return properties.hosting().scheme() + "://" + hostname;
	}

	/** "Host: Site.Example.com:8088" -> "site.example.com"; null when absent. */
	public static String normalizeHost(String hostHeader) {
		if (hostHeader == null || hostHeader.isBlank()) {
			return null;
		}
		String hostname = hostHeader.trim().toLowerCase(Locale.ROOT);
		int port = hostname.lastIndexOf(':');
		if (port > 0) {
			hostname = hostname.substring(0, port);
		}
		return hostname.endsWith(".") ? hostname.substring(0, hostname.length() - 1) : hostname;
	}

	/**
	 * DNS label for a branch alias: {@code <slug>-git-<branch>}. Labels are capped at 63
	 * characters, so long branch names are shortened and made unique with a short hash.
	 */
	public static String branchLabel(String slug, String branch) {
		String cleaned = branch.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
		String label = slug + "-git-" + (cleaned.isEmpty() ? "branch" : cleaned);
		if (label.length() <= MAX_LABEL) {
			return label;
		}
		String hash = sha256(branch).substring(0, 6);
		return label.substring(0, MAX_LABEL - 7).replaceAll("-+$", "") + "-" + hash;
	}

	private static String sha256(String value) {
		try {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
