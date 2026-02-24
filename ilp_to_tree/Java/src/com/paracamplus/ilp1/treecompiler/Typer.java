package com.paracamplus.ilp1.treecompiler;

import java.util.*;

import com.paracamplus.ilp1.compiler.CompilationException;
import com.paracamplus.ilp1.interfaces.*;
import com.paracamplus.ilp1.compiler.interfaces.*;
import com.paracamplus.ilp1.treecompiler.tast.*;
import com.paracamplus.ilp1.treecompiler.interfaces.*;
import com.paracamplus.ilp1.treecompiler.TypingException;

public class Typer implements IASTvisitor<ITASTexpression, Void, TypingException> {

    protected final IOperatorEnvironment operatorEnvironment;
    protected final IGlobalVariableEnvironment globalVariableEnvironment;

    protected final Deque<Map<String, ITASTvariable>> envStack;
    protected Map<String, Type> functionTypes = new HashMap<String, Type>();
    ;


    public Typer(IOperatorEnvironment ioe, IGlobalVariableEnvironment igve) {
        this.operatorEnvironment = ioe;
        this.globalVariableEnvironment = igve;
        this.envStack = new ArrayDeque<>();
        enterScope();
        initBuiltins();
    }

    private void initBuiltins() {
        bindVariableAs("pi", new TASTvariable("pi", Type.FLOAT));
        functionTypes.put("print", Type.BOOL);
        functionTypes.put("type_of", Type.STRING);
        functionTypes.put("to_string", Type.STRING);
    }

    protected void enterScope() {
        envStack.push(new HashMap<>());
    }

    protected void leaveScope() {
        if (envStack.isEmpty())
            throw new IllegalStateException("Scope stack underflow");
        envStack.pop();
    }

    protected void bindVariableAs(String varName, ITASTvariable var) {
        envStack.peek().put(varName, var);
    }

    protected ITASTvariable lookupVariable(String varName) {
        for (Map<String, ITASTvariable> scope : envStack) {
            if (scope.containsKey(varName))
                return scope.get(varName);
        }
        return null;
    }

    protected void typeError(String msg) throws TypingException {
        throw new TypingException("Type error: " + msg);
    }

    public TASTprogram visit(IASTprogram iast) throws TypingException {
        ITASTexpression body = iast.getBody().accept(this, null);
        return new TASTprogram(body, body.getType());
    }

    @Override
    public ITASTexpression visit(IASTinteger iast, Void context) throws TypingException {
        return new TASTinteger(iast.getDescription(), Type.INT);
    }

    @Override
    public ITASTexpression visit(IASTboolean iast, Void context) throws TypingException {
        return new TASTboolean(iast.getDescription(), Type.BOOL);
    }

    @Override
    public ITASTexpression visit(IASTfloat iast, Void context) throws TypingException {
        return new TASTfloat(iast.getDescription(), Type.FLOAT);
    }

    @Override
    public ITASTexpression visit(IASTstring iast, Void context) throws TypingException {
        return new TASTstring(iast.getValue(), Type.STRING);
    }

    @Override
    public ITASTexpression visit(IASTvariable iast, Void context)
            throws TypingException {
        // ON recherche dans l'environement local
        ITASTvariable tvar = lookupVariable(iast.getName());
        if (tvar != null) return tvar;

        // Puis dans le global si on a pas trouvé, là il reste que les fonctions
        Type t = functionTypes.get(iast.getName());
        if (t != null) return new TASTvariable(iast.getName(), Type.FUNCTION);

        typeError("Non defined variable: " + iast.getName());
        return null;
    }

    @Override
    public ITASTexpression visit(IASTunaryOperation iast, Void context) throws TypingException {
        ITASTexpression te = iast.getOperand().accept(this, context);

        try {
            if (this.operatorEnvironment.getUnaryOperator(iast.getOperator()).equals("ILP_Not")){
                return new TASTunaryOperation(iast.getOperator(), te, Type.BOOL);
            }
        } catch (CompilationException e) {
            throw new RuntimeException(e);
        }
        // IL reste que le '-'
        if (Type.isNumeric(te.getType())) return new TASTunaryOperation(iast.getOperator(), te, te.getType());

        throw new TypingException("Minus applied on non numeric: " + te);


    }

    protected ITASTexpression
    typePlus(IASTbinaryOperation iast, ITASTexpression l, ITASTexpression r)
            throws TypingException {

        // Si un des deux est string => string
        if (l.getType() == Type.STRING || r.getType() == Type.STRING) {
            // Précondition: le getOPerator retourne +
            return new TASTbinaryOperation(iast.getOperator(), l, r, Type.STRING);
        }
        // Après la concaténation l'addition n'a de sens que pour des numériques
        if (Type.isNumeric(l.getType()) && Type.isNumeric(r.getType())) {
            if (l.getType() == Type.FLOAT || r.getType() == Type.FLOAT) {
                return new TASTbinaryOperation(iast.getOperator(), l, r, Type.FLOAT);
            }
            // SI les deux numériques ne sont pas float alors 'est des int
            return new TASTbinaryOperation(iast.getOperator(), l, r, Type.INT);
        }

        throw new TypingException("PLUS applied on non coherent arguments: " + l.getType() + " " + r.getType());
    }


    protected ITASTexpression typeNumeric(
            IASTbinaryOperation iast,
            String op,
            ITASTexpression l,
            ITASTexpression r) throws TypingException {

        if (Type.isNumeric(l.getType()) && Type.isNumeric(r.getType())) {
            if (l.getType() == Type.FLOAT || r.getType() == Type.FLOAT) {
                return new TASTbinaryOperation(iast.getOperator(), l, r, Type.FLOAT);
            }

            return new TASTbinaryOperation(iast.getOperator(), l, r, Type.INT);
        }

        throw new TypingException("Binary operation " + op + " applied on non numerics: " + l.getType() + r.getType());

    }

    protected ITASTexpression
    typeModulo(IASTbinaryOperation iast,
               ITASTexpression l,
               ITASTexpression r) throws TypingException {
        if (l.getType() == Type.INT && r.getType() == Type.INT) {
            return new TASTbinaryOperation(iast.getOperator(), l, r, Type.INT);
        }

        throw new TypingException("Modulo applied on non Integers: " + l.getType() + r.getType());
    }

    protected ITASTexpression typeAlwaysBool(
            IASTbinaryOperation iast,
            ITASTexpression l,
            ITASTexpression r) throws TypingException {

        // Pour: AND, OR ,XOR, = , != on a pas de restriction sur les opérondes
        return new TASTbinaryOperation(iast.getOperator(), l, r, Type.BOOL);

    }

    protected ITASTexpression
    typeComparison(IASTbinaryOperation iast,
                   String op,
                   ITASTexpression l,
                   ITASTexpression r) throws TypingException {

        if (l.getType() == Type.STRING && r.getType() == Type.STRING) {
            return new TASTbinaryOperation(iast.getOperator(), l, r, Type.BOOL);
        }

        if (Type.isNumeric(l.getType()) && Type.isNumeric(r.getType())) {
            return new TASTbinaryOperation(iast.getOperator(), l, r, Type.BOOL);
        }


        throw new TypingException("Comparaison operation " + op + " applied on non coherent types"
                + ": " + l.getType() + r.getType());

    }

    @Override
    public ITASTexpression visit(IASTbinaryOperation iast, Void context)
            throws TypingException {

        try {
            ITASTexpression l = iast.getLeftOperand().accept(this, context);
            ITASTexpression r = iast.getRightOperand().accept(this, context);
            String op = operatorEnvironment.getBinaryOperator(iast.getOperator());

            switch (op) {
                case "ILP_Plus":
                    return typePlus(iast, l, r);

                case "ILP_Times":
                case "ILP_Minus":
                case "ILP_Divide":
                    return typeNumeric(iast, op, l, r);

                case "ILP_Modulo":
                    return typeModulo(iast, l, r);

                case "ILP_GreaterThan":
                case "ILP_GreaterThanOrEqual":
                case "ILP_LessThan":
                case "ILP_LessThanOrEqual":
                    return typeComparison(iast, op, l, r);

                case "ILP_And":
                case "ILP_Or":
                case "ILP_Xor":
                case "ILP_Equal":
                case "ILP_NotEqual":
                    return typeAlwaysBool(iast, l, r);

                default:
                    throw new TypingException("Binary operator " + op + " cannot be typed");
            }

        } catch (CompilationException e) {
            throw new TypingException(e);
        }
    }


    @Override
    public ITASTexpression visit(IASTsequence iast, Void context) throws TypingException {
        IASTexpression[] es = iast.getExpressions();
        ITASTexpression[] tes = new ITASTexpression[es.length];

        for (int i = 0; i < es.length; i++) {
            tes[i] = es[i].accept(this, context);
        }
        return new TASTsequence(tes, tes[es.length - 1].getType());
    }

    @Override
    public ITASTexpression visit(IASTalternative iast, Void context) throws TypingException {
        ITASTexpression c = iast.getConsequence().accept(this, context);

        // Sans else
        if (!iast.isTernary()) {
            return new TASTalternative(iast.getCondition().accept(this, context), c, null, c.getType());
        }
        //TERNAIRE
        ITASTexpression a = iast.getAlternant().accept(this, context);

        return new
                TASTalternative(iast.getCondition().accept(this, context), c, a, Type.unify(c.getType(), a.getType()));
    }

    @Override
    public ITASTexpression visit(IASTblock iast, Void context) throws TypingException {

        this.enterScope();

        IASTblock.IASTbinding[] bds = iast.getBindings();
        ITASTblock.ITASTbinding[] tbds = new ITASTblock.ITASTbinding[bds.length];

        for (int i = 0; i < bds.length; i++) {
            ITASTexpression ini_t = bds[i].getInitialisation().accept(this, context);
            tbds[i] = new TASTblock.TASTbinding(new TASTvariable(bds[i].getVariable().getName(), ini_t.getType()), ini_t);
            ITASTblock.ITASTbinding curr_b = tbds[i];
            bindVariableAs(curr_b.getVariable().getName(), curr_b.getVariable());
        }

        ITASTexpression b = iast.getBody().accept(this, context);

        this.leaveScope();
        return new TASTblock(tbds, b, b.getType());
    }

    @Override
    public ITASTexpression visit(IASTinvocation iast, Void context)
            throws TypingException {

        IASTexpression f = iast.getFunction();

        if(f instanceof IASTvariable){
            IASTexpression[] args = iast.getArguments();
            ITASTexpression[] argst = new ITASTexpression[args.length];
            for (int i = 0; i < args.length; i++) {
                argst[i] = args[i].accept(this, context);
            }
            System.out.println("Dans le typer j'ai le nom : " + ((IASTvariable) f).getName());
            return new TASTinvocation(f.accept(this, context),
                                        argst,
                                        functionTypes.get(((IASTvariable) f).getName()));
        }else{
            throw new TypingException("Invocation expression must be a named variable");
        }
    }

}
