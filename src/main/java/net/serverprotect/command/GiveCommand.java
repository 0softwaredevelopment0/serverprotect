package net.serverprotect.command;

import net.serverprotect.language.Phrase;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.ChatMessage;
import net.serverprotect.utility.Color;
import net.serverprotect.utility.ItemUtils;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public class GiveCommand {
  public static void runCommand(CommandSender sender, String commandName, boolean permission, String[] args) {
    if (!permission) {
      Chat.sendMessage(sender, new ChatMessage(Phrase.build(Phrase.NO_PERMISSION)).build());
      return;
    }

    Integer itemId = CommandParser.parseGivableItemId(args);
    if (itemId == null) {
      Chat.sendMessage(sender, new ChatMessage(Phrase.build(Phrase.MISSING_PARAMETERS, Color.WHITE, "/" + commandName + " give <itemId>")).build());
      return;
    }

    ItemStack item = ItemUtils.getGivableItem(itemId);
    if (item == null) {
      Chat.sendMessage(sender, new ChatMessage(Phrase.build(Phrase.INVALID_ITEM_ID)).build());
      return;
    }

    if (!(sender instanceof Player)) {
      Chat.sendMessage(sender, new ChatMessage(Phrase.build(Phrase.ACTION_NOT_SUPPORTED)).build());
      return;
    }

    Player player = (Player) sender;
    player.getInventory().addItem(item);
  }
}
