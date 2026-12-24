
package io.mosip.kernel.uingenerator.test.service;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import java.lang.reflect.Field;
import java.util.Optional;

import org.junit.Before;
import org.junit.Test;

import io.mosip.kernel.uingenerator.entity.UinEntityAssigned;
import io.mosip.kernel.uingenerator.repository.UinRepositoryAssigned;
import io.mosip.kernel.uingenerator.service.impl.UinServiceImpl;
import io.mosip.kernel.uingenerator.util.UinBloomFilter;

public class UinServiceBloomFilterTest {

    private UinServiceImpl service;
    private UinRepositoryAssigned repository;
    private UinBloomFilter filter;

    @Before
    public void setUp() throws Exception {
        service = new UinServiceImpl();
        repository = mock(UinRepositoryAssigned.class);
        filter = new UinBloomFilter(1000, 0.001);

        setField("uinRepositoryAssigned", repository);
        setField("uinBloomFilter", filter);
    }

    private void setField(String name, Object value) throws Exception {
        Field field = UinServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }

    @Test
    public void shouldSkipDatabaseForDefinitelyNewUin() {
        String uin = "1234567890123456789012345678";

        assertFalse(service.uinExist(uin));
        verify(repository, never()).findById(uin);
    }

    @Test
    public void shouldCheckDatabaseForPossibleExistingUin() {
        String uin = "1234567890123456789012345678";
        filter.add(uin);

        when(repository.findById(uin))
                .thenReturn(Optional.of(mock(UinEntityAssigned.class)));

        assertTrue(service.uinExist(uin));
        verify(repository).findById(uin);
    }

    @Test
    public void shouldHandleBloomFilterFalsePositive() {
        String uin = "1234567890123456789012345678";
        filter.add(uin);

        when(repository.findById(uin)).thenReturn(Optional.empty());

        assertFalse(service.uinExist(uin));
        verify(repository).findById(uin);
    }

    @Test
    public void shouldReturnFalseForNullOrBlankUin() {
        assertFalse(service.uinExist(null));
        assertFalse(service.uinExist(" "));
        verifyNoInteractions(repository);
    }
}
