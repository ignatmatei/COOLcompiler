package cool.structures;

import java.util.*;

public class MethodSymbol extends Symbol {
    private TypeSymbol returnType;
    private List<FormalSymbol> formals;
    private ClassSymbol ownerClass;
    private int offset; // Offset in dispatch table

    public MethodSymbol(String name, ClassSymbol ownerClass) {
        super(name);
        this.ownerClass = ownerClass;
        this.formals = new ArrayList<>();
    }

    public TypeSymbol getReturnType() {
        return returnType;
    }

    public void setReturnType(TypeSymbol returnType) {
        this.returnType = returnType;
    }

    public List<FormalSymbol> getFormals() {
        return formals;
    }

    public void addFormal(FormalSymbol formal) {
        formals.add(formal);
    }

    public ClassSymbol getOwnerClass() {
        return ownerClass;
    }

    public int getOffset() {
        return offset;
    }

    public void setOffset(int offset) {
        this.offset = offset;
    }
}
