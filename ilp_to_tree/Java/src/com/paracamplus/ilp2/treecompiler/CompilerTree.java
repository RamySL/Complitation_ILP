package com.paracamplus.ilp2.treecompiler;

import java.io.IOException;
import java.io.Writer;
import java.io.BufferedWriter;
import java.io.StringWriter;

import java.util.Arrays;
import java.util.Set;
import java.util.Map;
import java.util.HashMap;

import com.paracamplus.ilp1.compiler.CompilationException;
import com.paracamplus.ilp1.treecompiler.tast.TASTvariable;
import com.paracamplus.ilp1.treecompiler.interfaces.ITASTexpression;
import com.paracamplus.ilp1.treecompiler.interfaces.ITASTvariable;
import com.paracamplus.ilp1.treecompiler.interfaces.ITASTinvocation;
import com.paracamplus.ilp1.treecompiler.tast.Type;
import com.paracamplus.ilp2.treecompiler.interfaces.ITASTvisitor;
import com.paracamplus.ilp2.treecompiler.interfaces.ITASTloop;
import com.paracamplus.ilp2.treecompiler.interfaces.ITASTfunctionDefinition;
import com.paracamplus.ilp2.treecompiler.interfaces.ITASTassignment;
import com.paracamplus.ilp2.treecompiler.interfaces.ITASTprogram;

public class CompilerTree extends com.paracamplus.ilp1.treecompiler.CompilerTree
  implements ITASTvisitor<Void, Void, CompilationException> {

  public CompilerTree() {
    super();
    strCollect = new StringCollector();
    funNames = new HashMap<String,String>();
  }
  // Name -> Label
  protected HashMap<String,String> funNames;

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

  public void visit(ITASTprogram iast, Void context)
    throws CompilationException {
    emit(treeProgramPrefix);
    strCollect.collect(iast);

    emit("/* String Litterals */\n");
    for (Map.Entry<String,String> e : strCollect.getStringTable().entrySet()) {
      emit("label " + e.getValue() + " \"" + escape(e.getKey()) + "\"\n");
    }
    emit("\n");

    // Associate to each function a label *before* function definition
    // emission. Needed to have label already mapped for mutually
    // recurive functions
    for(ITASTfunctionDefinition f: iast.getFunctionDefinitions()){
      String fname = f.getName();
      String funLabel = newLabel();
      funNames.put(fname,funLabel);
    }

    emit("/* Function Definitions */\n");
    for(ITASTfunctionDefinition f: iast.getFunctionDefinitions()){
      emit("/* function : "+f.getFunctionVariable().getName()+" */\n");
      visit(f,context);
      emit("\n");
    }
    emit("\n");
    emit("/* Main */\n");
    emit("# Routine main\n");
    emit("label main\n");
    emit("sxp ");
    indent();
    iast.getBody().accept(this, context);
    dedent();
    emit("\nlabel end\n");
  }

  public void visit(ITASTfunctionDefinition iast, Void context)
    throws CompilationException {

    String fname = iast.getName();
    String funLabel = funNames.get(fname);
    emit("");
    emit("# Routine: " + funLabel + "\n");
    emit("label " + funLabel + "\n");
    indent();

    /* Parameters handling: bind variable to its arg name */
    ITASTvariable[] params = iast.getVariables();
    int intArg = 0;
    int floatArg = 0;

    for (int i = 0; i < params.length; i++) {
      String name;
      if (((TASTvariable) params[i]).getType() == Type.FLOAT) {
        name = "fi" + floatArg;
        floatArg++;
      } else {
        name = "i" + intArg;
        intArg++;
      }
      // Note : Ici c'est vrai que les autres defs vont écraser les params des anciennes
      // mais ce n'est pas grave pcq on génère le corp avant que l'écrasement soit fait
      envStack.peek().put(params[i].getName(), name);
    }

    emit("# Body\n");
    emit("move\n");
    if (((ITASTexpression) iast.getBody()).getType() == Type.FLOAT)
      emit("temp fv\n");
    else
      emit("temp rv\n");

    iast.getBody().accept(this, context);
    emit("label end\n");
  }


  @Override
  public Void visit(ITASTloop iast, Void context) throws CompilationException {
    /*
    abel Ltest
    cjump ne <cond> const 0 Lbody Lend
    label Lbody
    sxp <body>
    jump Ltest
    label Lend
     */
    String lTest =  newLabel();
    String lBody =  newLabel();
    String lEnd =  newLabel();
    newLine();
    emit("eseq"); newLine();
    enterSeq();
    emit("label " + lTest);newLine();
    emit("cjump ne const 0 ");
    iast.getCondition().accept(this, context);
    emit("name " + lBody + " name " + lEnd); newLine();
    emit("label " + lBody); newLine();
    emit("sxp ");
    iast.getBody().accept(this, context);newLine();
    emit("jump name " + lTest);newLine();
    emit("label " + lEnd);newLine();
    exitSeq();
    emit("const 0");newLine();

    return null;
  }

  public static boolean isFloatTemp(String tmp){
    return tmp.startsWith("f");
  }
  // Note: Bonne
  @Override
  public Void visit(ITASTassignment iast, Void context) throws CompilationException {

    String tmp = this.lookupVariable(iast.getVariable().getName());
    boolean newGLobal = (tmp == null);

    if (iast.getType() == Type.FLOAT){
      if(tmp == null || !isFloatTemp(tmp))
        tmp = newFloatTemp();
    }
    else {
      if(tmp == null || isFloatTemp(tmp))
        tmp = newTemp();
    }

    if (newGLobal)
        this.envStack.getLast().put(iast.getVariable().getName(), tmp);

    emit("eseq \n");
    emitMoveToTemp(tmp, iast.getExpression());newLine();
    emit("temp " + tmp); newLine();

    return null;

  }

  @Override
	public Void visit(ITASTinvocation iast, Void context)
    throws CompilationException {
    ITASTexpression function =  iast.getFunction();
    ITASTvariable v = (ITASTvariable) function;
    // primitiv// e, call super method
    // Si ce n'est pas une primitif alors on sait que la réponse est PARAM

    //funNames.keySet().forEach(System.out::println);
    if(!funNames.containsKey(v.getName())) return super.visit(iast,context);
    else{
      ITASTexpression[] args =  iast.getArguments();
      emitCall(funNames.get(v.getName()), iast.getType(), args);
    }

    return null;

  }
}
