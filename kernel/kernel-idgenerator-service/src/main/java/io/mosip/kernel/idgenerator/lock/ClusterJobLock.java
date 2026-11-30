package io.mosip.kernel.idgenerator.lock;

import java.sql.PreparedStatement;
import java.sql.ResultSet;

import org.hibernate.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * Cluster-wide mutex for hourly UIN/VID maintenance jobs.
 * <p>
 * Uses PostgreSQL {@code pg_try_advisory_xact_lock} on the current transaction
 * connection so only one replica runs isolate, transfer, or expiry at a time.
 * The lock is held until that transaction commits or rolls back. Callers must
 * invoke {@link #tryAcquire(String)} from an existing {@code @Transactional}
 * method.
 * </p>
 * <p>
 * Non-PostgreSQL databases (local H2) skip the lock and run the job.
 * </p>
 */
@Component
public class ClusterJobLock {

	private static final Logger LOGGER = LoggerFactory.getLogger(ClusterJobLock.class);

	/** Advisory-lock name for {@code UinTransferVerticle}. */
	public static final String UIN_TRANSFER = "kernel.idgenerator.uin-transfer";

	/** Advisory-lock name for {@code VidIsolatorVerticle}. */
	public static final String VID_ISOLATE = "kernel.idgenerator.vid-isolate";

	/** Advisory-lock name for {@code VidExpiryVerticle}. */
	public static final String VID_EXPIRY = "kernel.idgenerator.vid-expiry";

	@PersistenceContext
	private EntityManager entityManager;

	/**
	 * Tries to take the transaction-scoped advisory lock named {@code jobName}.
	 *
	 * @param jobName stable name shared by all replicas (see constants on this class)
	 * @return {@code true} when this replica should run the job
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public boolean tryAcquire(String jobName) {
		Session session = entityManager.unwrap(Session.class);
		boolean acquired = session.doReturningWork(connection -> {
			String product = connection.getMetaData().getDatabaseProductName();
			if (product == null || !product.toLowerCase().contains("postgresql")) {
				return true;
			}
			try (PreparedStatement statement = connection
					.prepareStatement("SELECT pg_try_advisory_xact_lock(hashtext(?))")) {
				statement.setString(1, jobName);
				try (ResultSet resultSet = statement.executeQuery()) {
					return resultSet.next() && resultSet.getBoolean(1);
				}
			}
		});
		if (!acquired) {
			LOGGER.info("Skipping job {}; another replica holds the lock", jobName);
		}
		return acquired;
	}
}
