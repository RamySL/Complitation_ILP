package com.paracamplus.ilp1.treecompiler;

import java.io.*;
import java.util.*;


import com.paracamplus.ilp1.compiler.CompilationException;
import com.paracamplus.ilp1.interfaces.*;
import com.paracamplus.ilp1.interpreter.operator.Negate;
import com.paracamplus.ilp1.interpreter.operator.UnaryOperator;
import com.paracamplus.ilp1.treecompiler.interfaces.*;
import com.paracamplus.ilp1.treecompiler.tast.*;
import com.paracamplus.ilp1.treecompiler.tast.Type;

public class CompilerTree implements ITASTvisitor<Void, Void, CompilationException>{

  protected Writer out;

  public CompilerTree () {
    this.labelCounter = 1;
    this.tempCounter = 1;
    this.envStack = new ArrayDeque<>();
    enterScope();
    strCollect= new StringCollector();
  }

  protected StringCollector strCollect;

  private long labelCounter;
  private long tempCounter;

  //Produce a fresh label name (e.g. L0, L1, ...)
  protected String newLabel() {
    long n = labelCounter++;
    return "L" + n;
  }

  // Produce a fresh temporary name (e.g. t0, t1, ...)
  protected String newTemp() {
    long n = tempCounter++;
    return "t" + n;
  }

  // Produce a fresh temporary name (e.g. t0, t1, ...)
  protected String newFloatTemp() {
    long n = tempCounter++;
    return "f" + n;
  }

  // ---------- Scoped environment mapping variable name -> temp name ----------
  // We use a stack of maps so we can enter/leave scopes easily.
  protected final Deque<Map<String,String>> envStack;

  protected void enterScope() {
    envStack.push(new HashMap<String,String>());
  }

  protected void leaveScope() {
    if (envStack.isEmpty()) throw new IllegalStateException("Scope stack underflow");
    envStack.pop();
  }

  /**
   * Bind a variable name in the current scope to a fresh temporary and
   * return that temporary name. If the variable already exists in the
   * current scope, it will be shadowed by the new temp.
   */
  protected String bindFloatVariable(String varName) {
    String temp = newFloatTemp();
    envStack.peek().put(varName, temp);
    return temp;
  }


  // Lookup a variable name searching from innermost scope outwards.
  // Returns the temp name or null if not found.
  protected String lookupVariable(String varName) {
    for (Map<String,String> scope : envStack) {
      if (scope.containsKey(varName)) return scope.get(varName);
    }
    return null;
  }

  private int indentlevel = 0;

  protected void indent(){indentlevel++;}
  protected void dedent(){indentlevel--;}

  public void emit (String s) throws CompilationException {
    try {
      for (int i = 0; i < 2 * indentlevel; i++) {
        out.append(' ');
      }
      out.append(s);
    } catch (IOException e) {
      throw new CompilationException(e);
    }
  }

  protected void enterSeq() throws CompilationException {emit("seq\n"); indent();}
  protected void exitSeq() throws CompilationException {dedent(); emit("seq end\n");}

  protected void emitMoveConst(String temp, int v) throws CompilationException {
    emit("move\n");
    emit("temp " + temp + "\n");
    emit("const " + v + "\n");
  }

  protected void emitMoveToTemp(String temp, ITASTexpression e)
    throws CompilationException {
    emit("move\n");
    emit("temp " + temp + "\n");
    e.accept(this, null);
    emit("\n");
  }

  public String compile(ITASTprogram program)
    throws CompilationException {

    StringWriter sw = new StringWriter();
    try {
      out = new BufferedWriter(sw);
      visit(program, null);
      out.flush();
    } catch (IOException exc) {
      throw new CompilationException(exc);
    }
    return sw.toString();
  }

  protected String treeProgramPrefix =
    "/* == High Level Intermediate representation. == */\n";

  protected String escape(String s){
    return s.replace("\\", "\\\\")
      .replace("\"", "\\\"");
  }


  public Void visit(ITASTprogram iast, Void context)
    throws CompilationException {
    emit(treeProgramPrefix);
    strCollect.collect(iast);
    for (Map.Entry<String,String> e : strCollect.getStringTable().entrySet()) {
      emit("label " + e.getValue() + " \"" + escape(e.getKey()) + "\"\n");
    }
    emit("label main\n");
    emit("sxp\n");
    indent();
    iast.getBody().accept(this, context);
    dedent();
    emit("\nlabel end\n");
    return null;
  }

  @Override
  public Void visit(ITASTboolean iast, Void context)
  throws CompilationException {
    emit("const " + (iast.getValue()? 1: 0) + "\n");
    return null;
  }

  @Override
	public Void visit(ITASTinteger iast, Void context)
    throws CompilationException {
    emit("const " + iast.getValue().toString() + "\n");
    return null;
  }

  @Override
	public Void visit(ITASTfloat iast, Void context)
    throws CompilationException {
    emit("constF "+iast.getDescription().toString() + "\n");
    return null;
  }

  @Override
  public Void visit(ITASTstring iast, Void context)
    throws CompilationException {
      emit("name " + strCollect.getStringTable().get(iast.getValue()) + "\n");
      return null;
  }

  //TODO: working ?
  @Override
	public Void visit(ITASTvariable iast, Void context)
    throws CompilationException {
      emit("temp " + this.lookupVariable(iast.getMangledName()) + "\n");
      return null;
  }
  //TODO: working ?
  @Override
	public Void visit(ITASTunaryOperation iast, Void context)
    throws CompilationException {
      iast.getOperand();

      if(iast.getOperator().getName().startsWith("ILP_Negate")){
        emit("binop \n" + "xor " + "const 1");
      }else{
        // One case left is ILP_Opposite
        if(iast.getOperand().getType().equals(Type.FLOAT)){
          emit("binop \n" + "subF " + "constF 0.0");
        }else{
          emit("binop \n" + "sub " + "const 0");
        }
      }
      iast.getOperand().accept(this, context);
      return null;
    }

    //TODO: traite toutes les comp
  private void emitStringCompare(ITASTbinaryOperation iast, Void context, String relop)
    throws CompilationException {
      // On délègue à invocation
       this.visit(new TASTinvocation(new TASTvariable("strcmp", Type.FUNCTION),
               new ITASTexpression[]{iast.getLeftOperand(), iast.getRightOperand()}, Type.BOOL), context);
  }

  private void emitBoolOp(ITASTbinaryOperation iast, Void context)
    throws CompilationException {

    String op = iast.getOperator().getName();
    String r = newTemp();
    String lTrue = newLabel();
    String lFalse = newLabel();
    String lEnd = newLabel();

    emit("eseq\n");
    indent();
    enterSeq();
    if (op.equals("ILP_Or") || op.equals("ILP_And")) {
      boolean isOr = op.equals("ILP_Or");
      emit("cjump\n");
      emit(isOr ? "ne\n" : "eq\n");          // OR: a!=0, AND: a==0
      iast.getLeftOperand().accept(this, context);
      emit("\nconst 0\n");
      emit("name " + (isOr ? lTrue : lFalse) + "\n");
      emit("name " + (isOr ? lFalse : lTrue) + "\n");
      // short-circuit result
      emit("label " + (isOr ? lTrue : lFalse) + "\n");
      emitMoveConst(r, isOr ? 1 : 0);
      emit("jump name " + lEnd + "\n");
      // evaluate right operand
      emit("label " + (isOr ? lFalse : lTrue) + "\n");
      emitMoveToTemp(r, iast.getRightOperand());
    } else if (op.equals("ILP_Xor")) {

      String lBTrue = newLabel();
      String lBFalse = newLabel();

      // test A
      emit("cjump\n");
      emit("ne\n");
      iast.getLeftOperand().accept(this, context);
      emit("\nconst 0\n");
      emit("name " + lTrue + "\n");
      emit("name " + lFalse + "\n");

      // A true → test B
      emit("label " + lTrue + "\n");
      emit("cjump\n");
      indent();
      emit("ne\n");
      iast.getRightOperand().accept(this, context);
      emit("\nconst 0\n");
      emit("name " + lBTrue + "\n");
      emit("name " + lBFalse + "\n");
      dedent();

      emit("label " + lBTrue + "\n");
      emitMoveConst(r, 0);
      emit("jump name " + lEnd + "\n");
      emit("label " + lBFalse + "\n");
      emitMoveConst(r, 1);
      emit("jump name " + lEnd + "\n");

      // A false → result = B
      emit("label " + lFalse + "\n");
      emitMoveToTemp(r, iast.getRightOperand());
    }

    emit("label " + lEnd + "\n");
    exitSeq();
    emit("temp " + r + "\n");
    dedent();
  }

  private void emitRelOp(ITASTbinaryOperation iast, Void context, String relop)
    throws CompilationException {

    String r      = newTemp();
    String lTrue  = newLabel();
    String lFalse = newLabel();
    String lEnd   = newLabel();

    emit("eseq\n");
    indent();
    enterSeq();
    // cjump relop left right lTrue lFalse
    emit("cjump\n");
    indent();
    emit(relop + "\n");
    iast.getLeftOperand().accept(this, context);
    emit("\n");
    iast.getRightOperand().accept(this, context);
    emit("\n");
    emit("name " + lTrue + "\n");
    emit("name " + lFalse + "\n");
    dedent();
    // true branch → r := 1
    emit("label " + lTrue + "\n");
    emitMoveConst(r, 1);
    emit("jump name " + lEnd + "\n");
    // false branch → r := 0
    emit("label " + lFalse + "\n");
    emitMoveConst(r, 0);
    emit("label " + lEnd + "\n");
    exitSeq();
    emit("temp " + r + "\n");
    dedent();
  }

  private void emitBinOp(ITASTbinaryOperation iast, Void context, String opcode)
    throws CompilationException {
    emit("binop\n");
    emit(opcode);
    emit("\n");
    iast.getLeftOperand().accept(this, context);
    emit("\n");
    iast.getRightOperand().accept(this, context);
  }



  @Override
  public Void visit(ITASTbinaryOperation iast, Void context)
    throws CompilationException {
    String cName = iast.getOperator().getName();

    if (cName.endsWith("_STRING")) {
      String opcode;
      switch (cName) {
      case "ILP_Equal_STRING":                opcode = "eq";  break;
      case "ILP_NotEqual_STRING":             opcode = "ne"; break;
      case "ILP_LessThan_STRING":             opcode = "lt";  break;
      case "ILP_LessThanOrEqual_STRING":      opcode = "le"; break;
      case "ILP_GreaterThan_STRING":          opcode = "gt";  break;
      case "ILP_GreaterThanOrEqual_STRING":   opcode = "ge"; break;
      default:
        throw new CompilationException("Operator " + cName + " cannot be compiled");
      }
      emitStringCompare(iast, context, opcode);
      return null;
    }

    if (cName.equals("ILP_Or") || cName.equals("ILP_And") || cName.equals("ILP_Xor")) {
      emitBoolOp(iast,context);
      return null;
    }

    /* ---------- arithmetic ---------- */

    switch (cName) {
    case "ILP_Plus_INT":       emitBinOp(iast, context, "add");  return null;
    case "ILP_Plus_FLOAT":     emitBinOp(iast, context, "addF"); return null;
    case "ILP_Minus_INT":      emitBinOp(iast, context, "sub");  return null;
    case "ILP_Minus_FLOAT":    emitBinOp(iast, context, "subF"); return null;
    case "ILP_Times_INT":      emitBinOp(iast, context, "mul");  return null;
    case "ILP_Times_FLOAT":    emitBinOp(iast, context, "mulF"); return null;
    case "ILP_Divide_INT":     emitBinOp(iast, context, "div");  return null;
    case "ILP_Divide_FLOAT":   emitBinOp(iast, context, "divF"); return null;
    case "ILP_Modulo":         emitBinOp(iast, context, "mod");  return null;
    case "ILP_LessThan_INT":             emitRelOp(iast, context, "lt");  return null;
    case "ILP_LessThanOrEqual_INT":      emitRelOp(iast, context, "le"); return null;
    case "ILP_GreaterThan_INT":          emitRelOp(iast, context, "gt");  return null;
    case "ILP_GreaterThanOrEqual_INT":   emitRelOp(iast, context, "ge"); return null;
    case "ILP_LessThan_FLOAT":           emitRelOp(iast, context, "ltF");  return null;
    case "ILP_LessThanOrEqual_FLOAT":    emitRelOp(iast, context, "leF"); return null;
    case "ILP_GreaterThan_FLOAT":        emitRelOp(iast, context, "gtF");  return null;
    case "ILP_GreaterThanOrEqual_FLOAT": emitRelOp(iast, context, "geF"); return null;
    case "ILP_Equal_INT":
    case "ILP_Equal_BOOL":               emitRelOp(iast, context, "eq");  return null;
    case "ILP_NotEqual_INT":
    case "ILP_NotEqual_BOOL":            emitRelOp(iast, context, "ne"); return null;
    case "ILP_Equal_FLOAT":              emitRelOp(iast, context, "eqF");  return null;
    case "ILP_NotEqual_FLOAT":           emitRelOp(iast, context, "neF"); return null;
    default:
      throw new CompilationException("Operator " + cName + " cannot be compiled");
    }
  }

  @Override
	public Void visit(ITASTsequence iast, Void context)
    throws CompilationException {
       throw new CompilationException("ITASTsequence not implemented yet");
  }

  @Override
  public Void visit(ITASTalternative iast, Void context)
    throws CompilationException {
       throw new CompilationException("ITASTalternative not implemented yet");
  }

  /**
   * Bind a variable name in the current scope to a fresh temporary and
   * return that temporary name. If the variable already exists in the
   * current scope, it will be shadowed by the new temp.
   */
  protected String bindVariable(String varName) {
    String temp = newTemp();
    envStack.peek().put(varName, temp);
    return temp;
  }

  @Override
  public Void visit(ITASTblock iast, Void context)
    throws CompilationException {
    this.enterScope();
    emit("eseq \n");
    emit("seq\n");
    for (int i = 0; i < iast.getBindings().length ; i++) {
      String tmp = this.bindVariable(iast.getBindings()[i].getVariable().getName()) ;
      emit("move\n");
      emit("tmp " + tmp + "\n");
      iast.getBindings()[i].getInitialisation().accept(this, context);
    }
    emit("seq end\n");
    iast.getBody().accept(this, context);
    this.leaveScope();

    return null;
  }

  // handling of function returning bool, int, float and string.
  // functions that return void (e.g print) cant be handled here
  //TODO: le return type c'est pour savoir si c'est flotant ?
  protected void emitCall(String name, Type returnType, ITASTexpression[] args)
    throws CompilationException {
    emit("call " +
            name + "\n");

    for (int i = 0; i < args.length ; i++) {
      args[i].accept(this, null);
    }

    emit("call end\n");
  }

  @Override
	public Void visit(ITASTinvocation iast, Void context)
    throws CompilationException {
    ITASTexpression function =  iast.getFunction();
    ITASTvariable v = (ITASTvariable) function;
    String fname = v.getName();
    ITASTexpression[] args = iast.getArguments();
    if ("print".equals(fname)) {
      emit("eseq\n");
      indent();
      emit("sxp\n");
      indent();
      emit("call\n");
      indent();
      emit("name print\n");
      args[0].accept(this,null);
      emit("\n");
      dedent();
      emit("call end\n");
      dedent();
      emit("const 0");
      dedent();
    } else {
      emitCall(fname, iast.getType(), iast.getArguments());
    }
    return null;
  }
}
