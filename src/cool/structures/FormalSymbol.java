package cool.structures;

public class FormalSymbol extends Symbol {
    private TypeSymbol type;

    public FormalSymbol(String name) {
        super(name);
    }

    public TypeSymbol getType() {
        return type;
    }

    public void setType(TypeSymbol type) {
        this.type = type;
    }
}
