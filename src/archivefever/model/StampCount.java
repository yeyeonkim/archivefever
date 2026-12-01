package archivefever.model;

/** How many people the user knows pressed a stamp, and whether the user is one. */
public record StampCount(Stamp kind,int count,boolean mine) {
    public StampCount {if(kind==null)throw new IllegalArgumentException("stamp kind is required");}
}
