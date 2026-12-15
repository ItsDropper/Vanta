package dev.itsdropper.vanta.launcher.instance;
import java.util.Objects;
import java.util.function.Consumer;

/** Thread-scoped progress events from the real instance installation pipeline. */
public final class InstanceInstallationProgress {
 public enum Stage { RESOLVING_VERSION, PREPARING_INSTANCE, INSTALLING_GAME_FILES, INSTALLING_LOADER, FINALIZING }
 public record Update(Stage stage,String detail) {}
 @FunctionalInterface public interface InstallationAction { void run() throws Exception; }
 private static final ThreadLocal<Consumer<Update>> LISTENER=new ThreadLocal<>();
 private static final ThreadLocal<Update> LAST_UPDATE=new ThreadLocal<>();
 private InstanceInstallationProgress() {}
 public static void withListener(Consumer<Update> listener,InstallationAction action)throws Exception{
  Objects.requireNonNull(action,"action");
  LISTENER.set(listener);
  LAST_UPDATE.remove();
  try{action.run();}finally{LISTENER.remove();LAST_UPDATE.remove();}
 }
 public static void report(Stage stage,String detail){
  Consumer<Update> listener=LISTENER.get();
  if(listener==null||stage==null)return;
  Update update=new Update(stage,detail==null?"":detail);
  // Multiple meaningful operations often happen inside one stage. Suppress only
  // duplicate messages, not later details from the same stage.
  if(update.equals(LAST_UPDATE.get()))return;
  LAST_UPDATE.set(update);
  try{listener.accept(update);}
  catch(RuntimeException failure){System.err.println("Could not publish instance progress: "+failure.getMessage());}
 }
}