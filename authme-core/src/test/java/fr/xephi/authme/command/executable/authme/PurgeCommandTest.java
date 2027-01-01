package fr.xephi.authme.command.executable.authme;

import fr.xephi.authme.task.purge.PurgeService;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Calendar;
import java.util.Collections;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.hamcrest.MockitoHamcrest.argThat;

/**
 * Test for {@link PurgeCommand}.
 */
@ExtendWith(MockitoExtension.class)
class PurgeCommandTest {

    @InjectMocks
    private PurgeCommand command;

    @Mock
    private PurgeService purgeService;

    @Test
    void shouldHandleInvalidNumber() {
        // given
        String interval = "invalid";
        CommandSender sender = mock(CommandSender.class);

        // when
        command.executeCommand(sender, Collections.singletonList(interval));

        // then
        verify(sender).sendMessage(argThat(containsString("The value you've entered is invalid")));
        verifyNoInteractions(purgeService);
    }

    @Test
    void shouldRejectTooSmallInterval() {
        // given
        String interval = "29";
        CommandSender sender = mock(CommandSender.class);

        // when
        command.executeCommand(sender, Collections.singletonList(interval));

        // then
        verify(sender).sendMessage(argThat(containsString("You can only purge data older than 30 days")));
        verifyNoInteractions(purgeService);
    }

    @Test
    void shouldForwardToService() {
        // given
        String interval = "45";
        CommandSender sender = mock(CommandSender.class);

        // Capture the valid time window around execution. PurgeCommand uses the current
        // calendar date, so comparing against a timestamp calculated after execution is
        // inherently sensitive to test-runner scheduling delays.
        Calendar beforeExecution = Calendar.getInstance();
        beforeExecution.add(Calendar.DATE, -Integer.parseInt(interval));
        long earliestExpectedTimestamp = beforeExecution.getTimeInMillis();

        // when
        command.executeCommand(sender, Collections.singletonList(interval));

        Calendar afterExecution = Calendar.getInstance();
        afterExecution.add(Calendar.DATE, -Integer.parseInt(interval));
        long latestExpectedTimestamp = afterExecution.getTimeInMillis();

        // then
        ArgumentCaptor<Long> captor = ArgumentCaptor.forClass(Long.class);
        verify(purgeService).runPurge(eq(sender), captor.capture());
        assertThat(captor.getValue(), greaterThanOrEqualTo(earliestExpectedTimestamp));
        assertThat(captor.getValue(), lessThanOrEqualTo(latestExpectedTimestamp));
    }

}
