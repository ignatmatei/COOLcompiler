package cool.structures;

// Special marker class to represent an error type
// Used to suppress cascading errors in type checking
public class ErrorType extends ClassSymbol {
    public ErrorType() {
        super("$ErrorType");
    }
}
