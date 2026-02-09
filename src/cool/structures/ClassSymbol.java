package cool.structures;

import java.util.*;

public class ClassSymbol extends TypeSymbol {
    private ClassSymbol parent;
    private Scope attributeScope;
    private Map<String, MethodSymbol> methods;

    public ClassSymbol(String name) {
        super(name);
        this.attributeScope = new DefaultScope(null);
        this.methods = new LinkedHashMap<>();
    }

    public ClassSymbol getParent() {
        return parent;
    }

    public void setParent(ClassSymbol parent) {
        this.parent = parent;
        if (parent != null) {
            attributeScope = new DefaultScope(parent.attributeScope);
        }
    }

    public Scope getAttributeScope() {
        return attributeScope;
    }

    public boolean addAttribute(Symbol attribute) {
        return attributeScope.add(attribute);
    }

    public Symbol lookupAttribute(String name) {
        return attributeScope.lookup(name);
    }

    public boolean addMethod(MethodSymbol method) {
        if (methods.containsKey(method.getName())) {
            return false;
        }
        methods.put(method.getName(), method);
        return true;
    }

    public MethodSymbol lookupMethod(String name) {
        MethodSymbol method = methods.get(name);
        if (method != null) {
            return method;
        }
        if (parent != null) {
            return parent.lookupMethod(name);
        }
        return null;
    }

    public Map<String, MethodSymbol> getMethods() {
        return methods;
    }

    public boolean isSubclassOf(ClassSymbol other) {
        ClassSymbol current = this;
        while (current != null) {
            if (current == other) {
                return true;
            }
            current = current.parent;
        }
        return false;
    }
}
