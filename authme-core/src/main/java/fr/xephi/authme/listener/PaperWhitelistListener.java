package fr.xephi.authme.listener;

import fr.xephi.authme.premium.ipaccess.IpAccessControl;
import fr.xephi.authme.service.ValidationService;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerLoginEvent;

import javax.inject.Inject;

/**
 * Allows AuthMe's IP whitelist to replace only Paper's native player-whitelist denial when configured.
 */
public class PaperWhitelistListener implements Listener {

    @Inject
    private ValidationService validationService;

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPaperWhitelistLogin(PlayerLoginEvent event) {
        if (!validationService.shouldReplacePaperWhitelist()
            || event.getResult() != PlayerLoginEvent.Result.KICK_WHITELIST
            || !Bukkit.hasWhitelist() || event.getPlayer().isWhitelisted()) {
            return;
        }

        IpAccessControl.Decision decision = validationService.isIpAdmitted(event.getAddress());
        if (decision.allowed()) {
            event.allow();
        }
    }
}
