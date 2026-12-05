package bms.enchantcheck;
/** Pure rules shared by the menu and its regression checks. */
public final class CheckRules {
  public record Capacity(boolean limited,int used,int total,int free) {}
  public static Capacity capacity(boolean enabled,int used,int itemFree,int permissionLimit){
    int free=permissionLimit>0?permissionLimit-used:itemFree;
    return new Capacity(enabled,used,permissionLimit>0?permissionLimit:itemFree+used,enabled?Math.max(0,free):Integer.MAX_VALUE);
  }
  public static boolean needsLevel(int actual,int required){return actual==0||(required>0&&actual!=required);}
  public static boolean hasSpace(Capacity c,boolean alreadyApplied,boolean replacesExisting){return !c.limited()||alreadyApplied||replacesExisting||c.free()>0;}
  /** Removes ownership before delivery so close/quit/disable cannot return an item twice. */
  public static final class Escrow<T>{
    private T value;
    public T peek(){return value;}
    public void put(T v){if(value!=null)throw new IllegalStateException("Input occupied");value=java.util.Objects.requireNonNull(v);}
    public T take(){T result=value;value=null;return result;}
  }
}
