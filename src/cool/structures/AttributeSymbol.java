package cool.structures;

public class AttributeSymbol extends Symbol {
    private TypeSymbol type;
    private int offset; // Offset in object layout

    public AttributeSymbol(String name) {
        super(name);
    }

    public TypeSymbol getType() {
        return type;
    }

    public void setType(TypeSymbol type) {
        this.type = type;
    }

    public int getOffset() {
        return offset;
    }

    public void setOffset(int offset) {
        this.offset = offset;
    }
}
