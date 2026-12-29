package fr.xephi.authme.listener;

import com.destroystokyo.paper.event.player.PlayerConnectionCloseEvent;

import java.lang.reflect.Constructor;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.UUID;

/** Creates Paper connection-close events across API revisions that changed the address type. */
final class PaperTestEventFactory {
    private PaperTestEventFactory() {
    }

    static PlayerConnectionCloseEvent connectionCloseEvent(String playerName) {
        try {
            Constructor<?> constructor = Arrays.stream(PlayerConnectionCloseEvent.class.getDeclaredConstructors())
                .filter(candidate -> {
                    Class<?>[] parameters = candidate.getParameterTypes();
                    return parameters.length == 4
                        && parameters[0] == UUID.class
                        && parameters[1] == String.class
                        && parameters[3] == boolean.class;
                })
                .findFirst()
                .orElseThrow(() -> new NoSuchMethodException("PlayerConnectionCloseEvent constructor"));

            InetAddress address = InetAddress.getLoopbackAddress();
            Class<?> addressType = constructor.getParameterTypes()[2];
            Object compatibleAddress = addressType.isInstance(address)
                ? address
                : new InetSocketAddress(address, 25565);
            return (PlayerConnectionCloseEvent) constructor.newInstance(
                UUID.randomUUID(), playerName, compatibleAddress, false);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("Unable to create PlayerConnectionCloseEvent for this Paper API", exception);
        }
    }
}
