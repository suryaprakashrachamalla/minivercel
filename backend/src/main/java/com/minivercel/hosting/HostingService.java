package com.minivercel.hosting;

import java.util.Locale;
import java.util.Optional;

import com.minivercel.config.AppProperties;
import com.minivercel.deployment.Deployment;
import com.minivercel.deployment.Domain;
import com.minivercel.deployment.DomainRepository;
import com.minivercel.deployment.DomainType;
import com.minivercel.project.Project;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns the mapping from hostnames to deployments.
 *
 * Every deployment gets its own immutable hostname. A project additionally has one production
 * hostname that points at whichever deployment is live. Promoting or rolling back is just
 * repointing that row: no files move, and the switch is atomic.
 */
@Service
public class HostingService {

	private final DomainRepository domains;

	private final AppProperties properties;

	public HostingService(DomainRepository domains, AppProperties properties) {
		this.domains = domains;
		this.properties = properties;
	}

	/** Registers the deployment's own URL. Call inside the transaction that marks it READY. */
	@Transactional
	public void publish(Project project, Deployment deployment) {
		String hostname = properties.hosting().hostnameFor(deployment.getUrlSlug());
		domains.save(new Domain(project, deployment, hostname, DomainType.DEPLOYMENT));
	}

	/** Points the project's production hostname at this deployment. */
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
		project.setProductionDeploymentId(deployment.getId());
	}

	/** Which artifact should answer a request for this Host header, if any. */
	@Transactional(readOnly = true)
	public Optional<String> resolveArtifact(String hostHeader) {
		if (hostHeader == null || hostHeader.isBlank()) {
			return Optional.empty();
		}
		String hostname = hostHeader.trim().toLowerCase(Locale.ROOT);
		int port = hostname.lastIndexOf(':');
		if (port > 0) {
			hostname = hostname.substring(0, port);
		}
		return domains.findArtifactKeyByHostname(hostname);
	}

}
