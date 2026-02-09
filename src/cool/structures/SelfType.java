package cool.structures;

// Special type representing SELF_TYPE in Cool
// SELF_TYPE refers to the runtime type of the current object
public class SelfType extends TypeSymbol {
    public SelfType() {
        super("SELF_TYPE");
    }
}
