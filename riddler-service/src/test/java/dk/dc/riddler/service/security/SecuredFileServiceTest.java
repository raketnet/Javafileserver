package dk.dc.riddler.service.security;

import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.service.FileService;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Proxy;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class SecuredFileServiceTest {
    private final TenantId tenant=new TenantId(UUID.randomUUID());
    private final AuthorizationPolicy policy=new AuthorizationPolicy(tenant);

    @Test void immutableGrantsAndExplicitTenant() {
        var grants=EnumSet.of(Permission.READ);
        var identity=new SecurityContext("subject",tenant,grants);
        grants.add(Permission.DELETE);
        policy.require(identity,Permission.READ);
        assertThrows(AccessDeniedException.class,()->policy.require(identity,Permission.DELETE));
        assertThrows(UnsupportedOperationException.class,()->identity.permissions().add(Permission.WRITE));
        assertFalse(identity.toString().contains("subject"));
        assertThrows(AccessDeniedException.class,()->policy.require(null,Permission.READ));
        assertThrows(AccessDeniedException.class,()->policy.require(
                new SecurityContext("subject",new TenantId(UUID.randomUUID()),Set.of(Permission.READ)),Permission.READ));
    }

    @Test void deniesEveryOperationBeforeTouchingStorage() {
        var calls=new AtomicInteger();
        var storage=(FileStorage)Proxy.newProxyInstance(FileStorage.class.getClassLoader(),
                new Class<?>[]{FileStorage.class},(p,m,a)-> {
                    calls.incrementAndGet();
                    throw new AssertionError(m.getName());
                });
        var service=new SecuredFileService(new FileService(storage,16),policy);
        var foreign=new SecurityContext("subject",new TenantId(UUID.randomUUID()),EnumSet.allOf(Permission.class));
        var empty=new SecurityContext("subject",tenant,Set.of());
        for(var identity:new SecurityContext[]{foreign,empty,null}) {
            assertThrows(AccessDeniedException.class,()->service.upload(identity,null));
            assertThrows(AccessDeniedException.class,()->service.find(identity,null));
            assertThrows(AccessDeniedException.class,()->service.list(identity,1,0));
            assertThrows(AccessDeniedException.class,()->service.download(identity,null));
            assertThrows(AccessDeniedException.class,()->service.delete(identity,null));
        }
        assertEquals(0,calls.get());
    }

    @Test void readDoesNotGrantMutation() throws Exception {
        var calls=new AtomicInteger();
        var storage=(FileStorage)Proxy.newProxyInstance(FileStorage.class.getClassLoader(),
                new Class<?>[]{FileStorage.class},(p,m,a)-> {
                    if(m.getName().equals("list")) { calls.incrementAndGet(); return List.of(); }
                    throw new AssertionError(m.getName());
                });
        var service=new SecuredFileService(new FileService(storage,16),policy);
        var reader=new SecurityContext("subject",tenant,Set.of(Permission.READ));
        assertTrue(service.list(reader,1,0).isEmpty());
        assertThrows(AccessDeniedException.class,()->service.upload(reader,null));
        assertThrows(AccessDeniedException.class,()->service.delete(reader,UUID.randomUUID()));
        assertEquals(1,calls.get());
    }
}
