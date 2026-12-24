package ml.mypals.carpetgui.screen.ruleGroup;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class RuleGroupLoader {
   public static final Logger LOGGER = LoggerFactory.getLogger("carpetguiplus-groups");
   public static final Path GROUPS_DIR = FabricLoader.getInstance().getConfigDir().resolve("carpetguiplus").resolve("groups");

   private RuleGroupLoader() {
   }

   /**
    * A group name becomes a file name inside {@link #GROUPS_DIR}, so it must be a
    * single plain file-name segment: no path separators, no {@code ..} traversal,
    * no absolute/drive forms, no characters that are illegal in file names on
    * Windows, and no trailing dot/space (also stripped by Windows). Non-ASCII
    * names (e.g. Chinese) stay allowed.
    */
   public static boolean isValidGroupName(String name) {
      if (name == null) {
         return false;
      }
      String trimmed = name.trim();
      if (trimmed.isEmpty() || trimmed.length() > 100 || !trimmed.equals(name)) {
         return false;
      }
      if (trimmed.equals(".") || trimmed.equals("..") || trimmed.endsWith(".") || trimmed.endsWith(" ")) {
         return false;
      }
      for (int i = 0; i < trimmed.length(); i++) {
         char c = trimmed.charAt(i);
         if (c < 0x20 || c == 0x7F || "/\\:*?\"<>|".indexOf(c) >= 0) {
            return false;
         }
      }
      return true;
   }

   /**
    * Resolves the file for a group name, or {@code null} when the name is invalid
    * or the result would not be a direct child of the groups directory.
    */
   public static Path resolveGroupFile(String name) {
      if (!isValidGroupName(name)) {
         return null;
      }
      Path target = GROUPS_DIR.resolve(name + ".txt").toAbsolutePath().normalize();
      return isDirectChildOfGroupsDir(target) ? target : null;
   }

   /** True only for a {@code .txt} file directly inside the groups directory (no subdirs, no traversal). */
   public static boolean isDirectChildOfGroupsDir(Path path) {
      if (path == null) {
         return false;
      }
      Path dir = GROUPS_DIR.toAbsolutePath().normalize();
      Path target = path.toAbsolutePath().normalize();
      if (!dir.equals(target.getParent())) {
         return false;
      }
      Path fileName = target.getFileName();
      return fileName != null && fileName.toString().endsWith(".txt");
   }

   public static List<RuleGroup> loadAll() {
      try {
         Files.createDirectories(GROUPS_DIR);
      } catch (IOException e) {
         LOGGER.error("Cannot create groups directory", e);
         return List.of();
      }

      List<RuleGroup> groups = new ArrayList<>();
      try (Stream<Path> files = Files.list(GROUPS_DIR)) {
         files.filter((p) -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".txt"))
               .sorted(Comparator.comparing((p) -> p.getFileName().toString()))
               .forEach((path) -> {
                  RuleGroup group = loadFile(path);
                  if (group != null) {
                     groups.add(group);
                  }
               });
      } catch (IOException e) {
         LOGGER.error("Failed to list groups directory", e);
      }
      return groups;
   }

   private static RuleGroup loadFile(Path path) {
      if (!isDirectChildOfGroupsDir(path)) {
         LOGGER.warn("Skipping group file outside groups directory: {}", path);
         return null;
      }
      String fileName = path.getFileName().toString();
      String groupName = fileName.substring(0, fileName.length() - 4);
      if (!isValidGroupName(groupName)) {
         LOGGER.warn("Skipping group file with invalid name: {}", fileName);
         return null;
      }
      try {
         List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
         List<RuleCommand> commands = new ArrayList<>();
         // Index-based ids: lines.indexOf(line) gave duplicate lines the same id.
         for (int i = 0; i < lines.size(); i++) {
            RuleCommand cmd = RuleCommand.tryParse(i, lines.get(i));
            if (cmd != null) {
               commands.add(cmd);
            }
         }
         return new RuleGroup(groupName, path, commands);
      } catch (IOException e) {
         LOGGER.error("Failed to read group file '{}'", fileName, e);
         return null;
      }
   }

   /** Deletes the group's file. The target is derived from the validated name, never from a stored path. */
   public static boolean delete(RuleGroup group) {
      if (group == null) {
         return false;
      }
      Path file = resolveGroupFile(group.name());
      if (file == null) {
         LOGGER.warn("Refusing to delete group with invalid name '{}'", group.name());
         return false;
      }
      try {
         return Files.deleteIfExists(file);
      } catch (IOException e) {
         LOGGER.error("Failed to delete group '{}'", group.name(), e);
         return false;
      }
   }

   public static boolean save(RuleGroup group) {
      if (group == null || group.filePath() == null) {
         return false;
      }
      if (!isValidGroupName(group.name())) {
         LOGGER.warn("Refusing to save group with invalid name '{}'", group.name());
         return false;
      }
      // Defense in depth: even a caller-built path must stay a direct .txt child
      // of the groups directory, so a crafted name/path cannot write elsewhere.
      if (!isDirectChildOfGroupsDir(group.filePath())) {
         LOGGER.warn("Refusing to save group '{}' outside groups directory: {}", group.name(), group.filePath());
         return false;
      }
      try {
         Files.createDirectories(GROUPS_DIR);
         List<String> lines = getStrings(group.commands());
         Files.write(group.filePath(), lines, StandardCharsets.UTF_8);
         return true;
      } catch (IOException e) {
         LOGGER.error("Failed to save group '{}' to file '{}'", group.name(), group.filePath().getFileName(), e);
         return false;
      }
   }

   private static @NotNull List<String> getStrings(List<RuleCommand> commands) {
      List<String> lines = new ArrayList<>();
      if (commands == null) {
         return lines;
      }
      for (RuleCommand cmd : commands) {
         if (cmd != null) {
            String line = cmd.toCommand(cmd.value());
            if (line != null && !line.isBlank()) {
               lines.add(line);
            }
         }
      }
      return lines;
   }
}
