package io.mosip.kernel.idgenerator.test.lock;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

import org.hibernate.Session;
import org.hibernate.jdbc.ReturningWork;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.test.util.ReflectionTestUtils;

import io.mosip.kernel.idgenerator.lock.ClusterJobLock;
import jakarta.persistence.EntityManager;

/**
 * Unit tests for {@link ClusterJobLock}.
 */
@RunWith(MockitoJUnitRunner.class)
public class ClusterJobLockTest {

	@Mock
	private EntityManager entityManager;

	@Mock
	private Session session;

	@Mock
	private Connection connection;

	@Mock
	private DatabaseMetaData databaseMetaData;

	@Mock
	private PreparedStatement preparedStatement;

	@Mock
	private ResultSet resultSet;

	@Test
	public void tryAcquireSkipsLockOnH2() throws Exception {
		ClusterJobLock lock = lockWithConnection("H2");
		assertTrue(lock.tryAcquire(ClusterJobLock.UIN_TRANSFER));
		Mockito.verify(connection, Mockito.never()).prepareStatement(Mockito.anyString());
	}

	@Test
	public void tryAcquireReturnsFalseWhenPostgresLockHeld() throws Exception {
		Mockito.when(resultSet.next()).thenReturn(true);
		Mockito.when(resultSet.getBoolean(1)).thenReturn(false);
		ClusterJobLock lock = lockWithPostgresQuery();
		assertFalse(lock.tryAcquire(ClusterJobLock.VID_ISOLATE));
	}

	@Test
	public void tryAcquireReturnsTrueWhenPostgresLockGranted() throws Exception {
		Mockito.when(resultSet.next()).thenReturn(true);
		Mockito.when(resultSet.getBoolean(1)).thenReturn(true);
		ClusterJobLock lock = lockWithPostgresQuery();
		assertTrue(lock.tryAcquire(ClusterJobLock.VID_EXPIRY));
	}

	private ClusterJobLock lockWithConnection(String product) throws Exception {
		Mockito.when(entityManager.unwrap(Session.class)).thenReturn(session);
		Mockito.when(connection.getMetaData()).thenReturn(databaseMetaData);
		Mockito.when(databaseMetaData.getDatabaseProductName()).thenReturn(product);
		Mockito.when(session.doReturningWork(ArgumentMatchers.<ReturningWork<Boolean>>any()))
				.thenAnswer(invocation -> {
					ReturningWork<Boolean> work = invocation.getArgument(0);
					return work.execute(connection);
				});
		ClusterJobLock lock = new ClusterJobLock();
		ReflectionTestUtils.setField(lock, "entityManager", entityManager);
		return lock;
	}

	private ClusterJobLock lockWithPostgresQuery() throws Exception {
		ClusterJobLock lock = lockWithConnection("PostgreSQL");
		Mockito.when(connection.prepareStatement(Mockito.anyString())).thenReturn(preparedStatement);
		Mockito.when(preparedStatement.executeQuery()).thenReturn(resultSet);
		return lock;
	}
}
