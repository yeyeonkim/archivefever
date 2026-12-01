package archivefever.model;

/** Someone on the member row of a diary page, the user first; wrote tells whether they collected anything that day. */
public record DiaryMember(String handle,String name,boolean wrote) {}
