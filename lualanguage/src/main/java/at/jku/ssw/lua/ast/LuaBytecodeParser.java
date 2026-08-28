package at.jku.ssw.lua.ast;

import static at.jku.ssw.lua.types.LuaNil.NIL;

import java.util.Stack;

import com.oracle.truffle.api.bytecode.BytecodeLabel;
import com.oracle.truffle.api.bytecode.BytecodeLocal;
import com.oracle.truffle.api.bytecode.BytecodeParser;

import at.jku.ssw.lua.LuaBytecodeRootNode;
import at.jku.ssw.lua.LuaBytecodeRootNodeGen;
import at.jku.ssw.lua.LuaLanguage;
import at.jku.ssw.lua.ast.AST.*;
import at.jku.ssw.lua.parsing.LocalVariable;
import at.jku.ssw.lua.parsing.LocalVariable.LocalVariableAccessor;
import at.jku.ssw.lua.parsing.LuaParser;
import at.jku.ssw.lua.parsing.Token;
import at.jku.ssw.lua.parsing.TokenType;
import at.jku.ssw.lua.types.LuaError;
import at.jku.ssw.lua.types.LuaMetaObject;
import at.jku.ssw.lua.types.UpvalueBox;
import at.jku.ssw.lua.utils.Tuple;
import com.oracle.truffle.api.source.Source;

public class LuaBytecodeParser implements BytecodeParser<LuaBytecodeRootNodeGen.Builder> {

    private final LuaLanguage lang;
    private final String sourceName;
    private final String sourceCode;
    private final Object _ENV;
    private final Source source;

    public LuaBytecodeParser(LuaLanguage lang, String sourceName, String sourceCode, Object env) {
        this.lang = lang;
        this.sourceName = sourceName;
        this.sourceCode = sourceCode;
        _ENV = env;
        source = Source.newBuilder(LuaLanguage.ID, sourceCode, sourceName).build();
    }

    @Override
    public void parse(LuaBytecodeRootNodeGen.Builder builder) {
        new LuaParser(sourceCode).parse().accept(new ByteCodeGenVisitor(builder));
    }

    private final class ByteCodeGenVisitor implements Visitor {

        private final LuaBytecodeRootNodeGen.Builder b;
        private final Stack<RootContext> rootContext = new Stack<>();

        private ByteCodeGenVisitor(LuaBytecodeRootNodeGen.Builder b) {
            this.b = b;
        }

        @Override
        public void visitFunctionDef(FunctionDefNode functionDefNode) {
            if (functionDefNode.isChunk()) {
                b.beginSource(source);
            }
            b.beginRoot();
            rootContext.push(new RootContext());
            if (functionDefNode.isChunk()) {
                assert functionDefNode.hasVararg();
                // unwrap params into plain Object[]
                var varargAccessor = functionDefNode.accessors()[functionDefNode.accessors().length - 1];
                BytecodeLocal chunkVararg = b.createLocal();
                varargAccessor.getVariable().initDeclared(chunkVararg);
                varargAccessor.getVariable().setWritten(functionDefNode.pos());
                b.beginStoreLocal(chunkVararg);
                b.beginUnwrapChunkParams();
                b.emitLoadArgument(varargAccessor.getVariable().argIdx);
                b.endUnwrapChunkParams();
                b.endStoreLocal();
            }
            var accessors = functionDefNode.accessors();
            for (int i = 0; i < accessors.length; i++) {
                LocalVariableAccessor access = accessors[i];
                if (access.isArgument() || functionDefNode.isChunk() && i == accessors.length - 1) {
                    // we do not need to make constant arguments mutable
                    // we also already took care of chunk vararg
                    continue;
                }
                // BytecodeLocal local = b.createLocal(variable.name, variable);
                BytecodeLocal local = b.createLocal();
                access.getVariable().initDeclared(local);
                b.beginStoreLocal(local);
                b.emitLoadArgument(access.getVariable().argIdx);
                b.endStoreLocal();
            }
            functionDefNode.body().accept(this);
            // add a return nil at the end to ensure propper return values
            b.beginReturn();
            b.emitLoadConstant(NIL);
            b.endReturn();
            rootContext.pop();
            String internalFuncName = "Defined at %s%s".formatted(sourceName, functionDefNode.pos().compactPos());
            LuaBytecodeRootNode lFunc = b.endRoot().setConstants(functionDefNode.captures().length > 0,
                            functionDefNode.accessors().length, functionDefNode.hasVararg(), _ENV, internalFuncName);
            if (!functionDefNode.isChunk()) {
                // if this is not the root function, we create a closure and put it on the operand
                // stack
                b.beginCreateClosure();
                b.emitLoadConstant(lFunc);
                // load variables to capture without unboxing
                for (var c : functionDefNode.captures()) {
                    if (c.isUpvalue()) {
                        b.beginTryExtractSingleFromMultiValue(c.getCaptureIdx());
                        b.emitLoadArgument(0);
                        b.endTryExtractSingleFromMultiValue();
                    } else {
                        if (c.isArgument()) {
                            b.emitLoadArgument(c.getVariable().argIdx);
                        } else {
                            b.emitLoadLocal(c.getVariable().getDeclared());
                        }
                    }
                }
                b.endCreateClosure();
            } else {
                b.endSource();
            }
        }

        @Override
        public void visitBlock(BlockNode blockNode) {
            if (blockNode.isLexicalBlock()) {
                b.beginBlock();
                rootContext.peek().blocks.push(new BlockContext());
            }
            for (var statement : blockNode.statements()) {
                statement.accept(this);
            }
            if (blockNode.isLexicalBlock()) {
                BlockContext bctx = rootContext.peek().blocks.pop();
                var toClose = bctx.toClose;
                while (!toClose.isEmpty()) {
                    var closableVar = toClose.pop();
                    // declaration of a closable value opens a try-finally and a block because
                    // try-finally only takes a singular child node
                    b.endBlock();
                    b.beginBlock(); // catch
                    emitClose(closableVar, true);
                    b.endBlock();
                    b.endTryCatchOtherwise();
                }
                b.endBlock();
            }
        }

        @Override
        public void visitReturn(ReturnNode returnNode) {
            b.beginReturn();
            AST[] expressions = returnNode.expressions();
            if (expressions.length == 0) {
                b.emitLoadConstant(NIL);
            } else if (expressions.length == 1) {
                expressions[0].accept(this);
            } else {
                b.beginPackAsMultivalue();
                for (var exp : expressions) {
                    exp.accept(this);
                }
                b.endPackAsMultivalue();
            }
            b.endReturn();
        }

        @Override
        public void visitError(ErrorNode errorNode) {
            b.beginThrowLuaError();
            errorNode.msg().accept(this);
            b.endThrowLuaError();
        }

        @Override
        public void visitNop(NopNode nopNode) {
            // do nothing
        }

        @Override
        public void visitGoto(GotoNode gotoNode) {
            // TODO only forward branches seem to be allowed
            b.emitBranch(gotoNode.label().bytecodeLabel);
        }

        @Override
        public void visitLabel(LabelNode labelNode) {
            // TODO
            throw new UnsupportedOperationException("labels not yet supported");
        }

        @Override
        public void visitWhile(WhileNode whileNode) {
            BytecodeLabel breakLabel = b.createLabel();
            whileNode.breakLabel().bytecodeLabel = breakLabel;
            b.beginWhile();
            b.beginToBoolean();
            whileNode.condition().accept(this);
            b.endToBoolean();
            whileNode.body().accept(this);
            b.endWhile();
            b.emitLabel(breakLabel);
        }

        @Override
        public void visitIf(IfNode ifNode) {
            if (ifNode.falseBody() == null) {
                b.beginIfThen();
                b.beginToBoolean();
                ifNode.trueCondition().accept(this);
                b.endToBoolean();
                b.beginBlock();
                ifNode.trueBody().accept(this);
                b.endBlock();
                b.endIfThen();
            } else {
                b.beginIfThenElse();
                b.beginToBoolean();
                ifNode.trueCondition().accept(this);
                b.endToBoolean();
                b.beginBlock();
                ifNode.trueBody().accept(this);
                b.endBlock();
                b.beginBlock();
                ifNode.falseBody().accept(this);
                b.endBlock();
                b.endIfThenElse();
            }
        }

        @Override
        public void visitDeclareLocal(LocalDeclarationNode localDeclarationNode) {
            LocalVariable myVar = localDeclarationNode.local().getVariable();
            BytecodeLocal bcLocal = b.createLocal();
            myVar.initDeclared(bcLocal);
            if (myVar.isBoxed()) {
                b.beginStoreLocal(bcLocal);
                b.emitBuiltinSupplier(() -> new UpvalueBox());
                b.endStoreLocal();
            }
            if (myVar.isClosable) {
                // init this variable with nil
                b.beginStoreLocal(bcLocal);
                b.emitLoadConstant(NIL);
                b.endStoreLocal();
                // wrap this in a try-catch-finally and a block
                b.beginTryCatchOtherwise(() -> emitClose(localDeclarationNode.local(), false));
                b.beginBlock();
                rootContext.peek().blocks.peek().toClose.push(localDeclarationNode.local());
            }
        }

        @Override
        public void visitAssignment(AssignmentNode assignmentNode) {
            AST[] locations = assignmentNode.locations();
            AST[] expressions = assignmentNode.expressions();
            if (locations.length == 1) {
                // prepare the assignment
                LocalVariableAccessor local = locations[0] instanceof LocalAccessNode localAccess
                                ? localAccess.local()
                                : null;
                if (local != null) {
                    beginStoreLuaLocal(local);
                } else {
                    IndexedAccessNode access = (IndexedAccessNode) locations[0];
                    b.beginIndexedStore();
                    access.obj().accept(this);
                    access.key().accept(this);
                }

                // emit the value
                if (expressions.length == 0) {
                    b.emitLoadConstant(NIL);
                } else if (expressions.length == 1) {
                    AST firstVal = expressions[0];
                    boolean multiProtection = canBeMultiValue(firstVal);
                    if (multiProtection) {
                        b.beginAdjustToOneValue();
                    }
                    firstVal.accept(this);
                    if (multiProtection) {
                        b.endAdjustToOneValue();
                    }
                } else {
                    b.beginAdjustToOneValue();
                    b.beginPackAsMultivalue();
                    for (var exp : expressions) {
                        exp.accept(this);
                    }
                    b.endPackAsMultivalue();
                    b.endAdjustToOneValue();
                }

                // do the assignment
                if (local != null) {
                    endStoreLuaLocal(local);
                } else {
                    b.endIndexedStore();
                }
            } else {
                boolean containsNonLocalStore = false;
                for (var loc : assignmentNode.locations()) {
                    if (!(loc instanceof LocalAccessNode)) {
                        containsNonLocalStore = true;
                        break;
                    }
                }
                if (containsNonLocalStore) {
                    // mixed locals and table assignments, here we need 2 stashes, one for table
                    // prep and one for values
                    b.beginBlock();
                    // create temporary stashes
                    BytecodeLocal tblPrepStash = b.createLocal();
                    BytecodeLocal valueStash = b.createLocal();
                    // prepare tables and keys
                    b.beginStoreLocal(tblPrepStash);
                    b.beginPackAsMultivalue();
                    for (var loc : locations) {
                        if (loc instanceof IndexedAccessNode indexed) {
                            indexed.obj().accept(this);
                            indexed.key().accept(this);
                        }
                    }
                    b.endPackAsMultivalue();
                    b.endStoreLocal();
                    // prepare values
                    b.beginStoreLocal(valueStash);
                    b.beginPackAsMultivalue();
                    for (var exp : expressions) {
                        exp.accept(this);
                    }
                    b.endPackAsMultivalue();
                    b.endStoreLocal();
                    // store values
                    int preppedIdx = 0;
                    for (int i = 0; i < locations.length; i++) {
                        if (locations[i] instanceof LocalAccessNode local) {
                            LocalVariableAccessor lAccess = local.local();
                            boolean shouldBeClosable = lAccess.getVariable().isClosable;
                            // local store
                            beginStoreLuaLocal(lAccess);
                            if (shouldBeClosable) {
                                b.beginCheckClosable();
                            }
                            b.beginTryExtractSingleFromMultiValue(i);
                            b.emitLoadLocal(valueStash);
                            b.endTryExtractSingleFromMultiValue();
                            if (shouldBeClosable) {
                                b.endCheckClosable();
                            }
                            endStoreLuaLocal(lAccess);
                        } else {
                            // indexed set into prepared table/key
                            b.beginIndexedStore();
                            // load table
                            b.beginTryExtractSingleFromMultiValue(preppedIdx++);
                            b.emitLoadLocal(tblPrepStash);
                            b.endTryExtractSingleFromMultiValue();
                            // load key
                            b.beginTryExtractSingleFromMultiValue(preppedIdx++);
                            b.emitLoadLocal(tblPrepStash);
                            b.endTryExtractSingleFromMultiValue();
                            // load value
                            b.beginTryExtractSingleFromMultiValue(i);
                            b.emitLoadLocal(valueStash);
                            b.endTryExtractSingleFromMultiValue();
                            b.endIndexedStore();
                        }
                    }
                    b.endBlock();
                } else {
                    // only locals
                    b.beginBlock();
                    // create temporary stash
                    BytecodeLocal multiStash = b.createLocal();
                    // store values into stash, flattening the last possibly multivalue
                    b.beginStoreLocal(multiStash);
                    b.beginPackAsMultivalue();
                    for (var exp : expressions) {
                        exp.accept(this);
                    }
                    b.endPackAsMultivalue();
                    b.endStoreLocal();
                    // store locals from stash
                    for (int i = 0; i < locations.length; i++) {
                        LocalVariableAccessor lAccess = ((LocalAccessNode) locations[i]).local();
                        beginStoreLuaLocal(lAccess);
                        b.beginTryExtractSingleFromMultiValue(i);
                        b.emitLoadLocal(multiStash);
                        b.endTryExtractSingleFromMultiValue();
                        endStoreLuaLocal(lAccess);
                    }
                    b.endBlock();
                }
            }
        }

        @Override
        public void visitEnvAccess(EnvAccessNode envAccessNode) {
            assert _ENV != null : "use NIL instead";
            // _ENV is a constant that is local to each chunk (i.e. parsed unit)
            b.emitLoadConstant(_ENV);
        }

        @Override
        public void visitAdjustNumberOfValues(AdjustNumberOfValuesNode adjustNumberOfValuesNode) {
            if (adjustNumberOfValuesNode.requested() == 0) {
                b.beginDropValues();
                adjustNumberOfValuesNode.multivalue().accept(this);
                b.endDropValues();
            } else if (adjustNumberOfValuesNode.requested() == 1) {
                if (canBeMultiValue(adjustNumberOfValuesNode.multivalue())) {
                    b.beginAdjustToOneValue();
                    adjustNumberOfValuesNode.multivalue().accept(this);
                    b.endAdjustToOneValue();
                } else {
                    // no need for adjustment, this is already one value
                    adjustNumberOfValuesNode.multivalue().accept(this);
                }
            } else {
                throw new IllegalArgumentException("pruning to multiple values is not allowed");
            }
        }

        @Override
        public void visitToNumberOrFail(ToNumberOrFailNode toNumberOrFailNode) {
            b.beginToNumberOrFail(toNumberOrFailNode.failFormat());
            toNumberOrFailNode.value().accept(this);
            b.endToNumberOrFail();
        }

        @Override
        public void visitFunctionCall(FunctionCallNode functionCallNode) {
            b.beginSourceSection(functionCallNode.pos().line(), functionCallNode.pos().col(), functionCallNode.pos().line(), functionCallNode.pos().col());
            b.beginFunctionCall(functionCallNode.pos().sourcePos());
            functionCallNode.callable().accept(this);
            for (var param : functionCallNode.parameters()) {
                param.accept(this);
            }
            b.endFunctionCall();
            b.endSourceSection();
        }

        @Override
        public void visitOopCall(OopCallNode oopCallNode) {
            b.beginBlock();
            // prep table
            BytecodeLocal objLocal = b.createLocal();
            b.beginStoreLocal(objLocal);
            oopCallNode.obj().accept(this);
            b.endStoreLocal();
            // prep key
            BytecodeLocal keyLocal = b.createLocal();
            b.beginStoreLocal(keyLocal);
            oopCallNode.key().accept(this);
            b.endStoreLocal();
            // prep callable
            BytecodeLocal callableLocal = b.createLocal();
            b.beginStoreLocal(callableLocal);
            b.beginIndexedAccess(false);
            b.emitLoadLocal(objLocal);
            b.emitLoadLocal(keyLocal);
            b.endIndexedAccess();
            b.endStoreLocal();

            // possibly resolve extension semantics
            b.beginIfThen(); // if callable == nil then callable = _ENV._EXT.<objType>.<key> end
            b.beginEquals();
            b.emitLoadLocal(callableLocal);
            b.emitLoadConstant(NIL);
            b.endEquals();
            // load possible deference to _ENV._EXT.<objType>.<key> into callable
            b.beginStoreLocal(callableLocal);
            b.beginResolveExtensionFunction(); // (env, tbl, key) -> callable
            oopCallNode.env().accept(this);
            b.emitLoadLocal(objLocal);
            b.emitLoadLocal(keyLocal);
            b.endResolveExtensionFunction();
            b.endStoreLocal();
            b.endIfThen();

            // do the call
            b.beginSourceSection(oopCallNode.pos().line(), oopCallNode.pos().col(), oopCallNode.pos().line(), oopCallNode.pos().col());
            b.beginFunctionCall(oopCallNode.pos().sourcePos());
            b.emitLoadLocal(callableLocal);
            // push 'self'
            b.emitLoadLocal(objLocal);
            // after function resolution, load parameters
            for (var param : oopCallNode.parameters()) {
                param.accept(this);
            }
            b.endFunctionCall();
            b.endSourceSection();
            b.endBlock();
        }

        @Override
        public void visitIndexedAccess(IndexedAccessNode indexedAccessNode) {
            b.beginIndexedAccess(true);
            indexedAccessNode.obj().accept(this);
            indexedAccessNode.key().accept(this);
            b.endIndexedAccess();
        }

        @Override
        public void visitLocalAccess(LocalAccessNode localAccessNode) {
            LocalVariableAccessor accessor = localAccessNode.local();
            LocalVariable lVar = accessor.getVariable();
            if (accessor.isUpvalue()) {
                if (lVar.isBoxed()) {
                    b.beginLoadBoxed();
                    b.beginTryExtractSingleFromMultiValue(accessor.getCaptureIdx());
                    b.emitLoadArgument(0);
                    b.endTryExtractSingleFromMultiValue();
                    b.endLoadBoxed();
                } else {
                    b.beginTryExtractSingleFromMultiValue(accessor.getCaptureIdx());
                    b.emitLoadArgument(0);
                    b.endTryExtractSingleFromMultiValue();
                }
            } else {
                if (lVar.isBoxed()) {
                    // boxed implies written implies not argument load
                    b.beginLoadBoxed();
                    b.emitLoadLocal(lVar.getDeclared());
                    b.endLoadBoxed();
                } else {
                    if (accessor.isArgument()) {
                        b.emitLoadArgument(lVar.argIdx);
                    } else {
                        b.emitLoadLocal(lVar.getDeclared());
                    }
                }
            }
        }

        @Override
        public void visitOr(OrNode orNode) {
            b.beginOr();
            orNode.left().accept(this);
            orNode.right().accept(this);
            b.endOr();
        }

        @Override
        public void visitAnd(AndNode andNode) {
            b.beginAnd();
            andNode.left().accept(this);
            andNode.right().accept(this);
            b.endAnd();
        }

        @Override
        public void visitNot(NotNode notNode) {
            b.beginNot();
            notNode.value().accept(this);
            b.endNot();
        }

        @Override
        public void visitBinaryOperation(BinaryOperationNode binaryOperationNode) {
            switch (binaryOperationNode.op()) {
                case DDOT -> {
                    b.beginConcat();
                    binOpValues(binaryOperationNode);
                    b.endConcat();
                }
                case LT -> {
                    b.beginLessThan();
                    binOpValues(binaryOperationNode);
                    b.endLessThan();
                }
                case LE -> {
                    b.beginLessEqual();
                    binOpValues(binaryOperationNode);
                    b.endLessEqual();
                }
                case EQ -> {
                    b.beginEquals();
                    binOpValues(binaryOperationNode);
                    b.endEquals();
                }
                case BOR -> {
                    b.beginBitwiseOr();
                    binOpValues(binaryOperationNode);
                    b.endBitwiseOr();
                }
                case BXOR -> {
                    b.beginBitwiseXor();
                    binOpValues(binaryOperationNode);
                    b.endBitwiseXor();
                }
                case BAND -> {
                    b.beginBitwiseAnd();
                    binOpValues(binaryOperationNode);
                    b.endBitwiseAnd();
                }
                case SHL -> {
                    b.beginBitwiseShl();
                    binOpValues(binaryOperationNode);
                    b.endBitwiseShl();
                }
                case SHR -> {
                    b.beginBitwiseShr();
                    binOpValues(binaryOperationNode);
                    b.endBitwiseShr();
                }
                case ADD -> {
                    b.beginAdd();
                    binOpValues(binaryOperationNode);
                    b.endAdd();
                }
                case SUB -> {
                    b.beginSub();
                    binOpValues(binaryOperationNode);
                    b.endSub();
                }
                case MULT -> {
                    b.beginMul();
                    binOpValues(binaryOperationNode);
                    b.endMul();
                }
                case DIV -> {
                    b.beginDiv();
                    binOpValues(binaryOperationNode);
                    b.endDiv();
                }
                case FDIV -> {
                    b.beginIDiv();
                    binOpValues(binaryOperationNode);
                    b.endIDiv();
                }
                case MOD -> {
                    b.beginMod();
                    binOpValues(binaryOperationNode);
                    b.endMod();
                }
                case EXPONENT -> {
                    b.beginPow();
                    binOpValues(binaryOperationNode);
                    b.endPow();
                }
                default -> throw new IllegalStateException("unknown binary operation " + binaryOperationNode.op());
            }
        }

        @Override
        public void visitUnaryOperation(UnaryOperationNode unaryOperationNode) {
            switch (unaryOperationNode.op()) {
                case BXOR -> {
                    b.beginBNot();
                    unaryOperationNode.value().accept(this);
                    b.endBNot();
                }
                case SUB -> {
                    b.beginUnm();
                    unaryOperationNode.value().accept(this);
                    b.endUnm();
                }
                case HASH -> {
                    b.beginLen();
                    unaryOperationNode.value().accept(this);
                    b.endLen();
                }
                default -> throw new IllegalStateException("unknown unary operation " + unaryOperationNode.op());
            }
        }

        @Override
        public void visitConstant(ConstantNode constantNode) {
            Token tk = constantNode.tok();
            if (tk.type() == TokenType.NIL) {
                b.emitLoadConstant(NIL);
            } else {
                b.emitLoadConstant(switch (tk.type()) {
                    case TRUE -> true;
                    case FALSE -> false;
                    case IDENT -> tk.stVal();
                    case LITERAL_STRING -> tk.stVal();
                    case NUMERAL -> {
                        if (tk.lVal() == -1) {
                            // this is a double
                            yield tk.nVal();
                        } else {
                            // this is a long
                            yield tk.lVal();
                        }
                    }
                    default -> throw new UnsupportedOperationException("unknown constant type " + tk.type());
                });
            }
        }

        @Override
        public void visitTableConstruction(TableConstructionNode tableConstructionNode) {
            b.beginBlock();
            BytecodeLocal tbl = b.createLocal();
            b.beginStoreLocal(tbl);
            b.emitCreateTable(lang);
            b.endStoreLocal();
            for (Tuple<AST, AST> kv : tableConstructionNode.keyVals()) {
                b.beginRawTableStore("bad argument #1 to 'rawset' (table expected, got %s)");
                b.emitLoadLocal(tbl);
                kv.x().accept(this);
                kv.y().accept(this);
                b.endRawTableStore();
            }
            b.emitLoadLocal(tbl);
            b.endBlock();
        }

        @Override
        public void visitForStep(ForStepNode forStepNode) {
            b.beginTryCatch();
            // try: _control = _control + _step
            b.beginStoreLocal(forStepNode.controlVar().getVariable().getDeclared());
            b.beginNumericForStep();
            b.emitLoadLocal(forStepNode.controlVar().getVariable().getDeclared());
            b.emitLoadLocal(forStepNode.step().getVariable().getDeclared());
            b.endNumericForStep();
            b.endStoreLocal();
            // catch LuaOverflowException: break
            b.emitBranch(forStepNode.breakLabel().bytecodeLabel);
            b.endTryCatch();
        }

        private void binOpValues(BinaryOperationNode binaryOp) {
            binaryOp.left().accept(this);
            binaryOp.right().accept(this);
        }

        private void emitClose(LocalVariableAccessor toClose, boolean isError) {
            /*-
             * FINALLY:
             * if toClose then
             *   getmetatable(toClose).__close(toClose [, theError])
             * end
             * if ERROR then
             *     rethrow the error
             * end
             */
            BytecodeLocal bcLocal = toClose.getVariable().getDeclared();
            b.beginIfThen(); // if toClose then
            b.beginToBoolean();
            b.emitLoadLocal(bcLocal); // toClose
            b.endToBoolean();
            b.beginFunctionCall("call.__close"); // __close(...)
            b.beginRawTableAccess("table as metatable expected, got %s"); // mtbl.__close
            b.beginBuiltinFunction(closable -> { // getmetatable(toClose)
                // load mtbl
                if (!(closable instanceof LuaMetaObject metaObject)) {
                    throw new LuaError("cannot close non-meta value");
                }
                return metaObject.getMetatable();
            });
            b.emitLoadLocal(bcLocal);
            b.endBuiltinFunction();
            b.emitLoadConstant("__close");
            b.endRawTableAccess();
            b.emitLoadLocal(bcLocal); // toClose
            if (isError) { // [, theError]
                b.beginGetErrorObject();
                b.emitLoadException();
                b.endGetErrorObject();
            }
            b.endFunctionCall();
            b.endIfThen();
            if (isError) {
                // rethrow
                b.beginRethrowLuaError();
                b.emitLoadException();
                b.endRethrowLuaError();
            }
        }

        private void beginStoreLuaLocal(LocalVariableAccessor accessor) {
            LocalVariable lVar = accessor.getVariable();
            if (accessor.isUpvalue()) {
                // writing to an upvalue is ALWAYS boxed
                assert lVar.isBoxed();
                b.beginStoreBoxed();
                b.beginTryExtractSingleFromMultiValue(accessor.getCaptureIdx());
                b.emitLoadArgument(0);
                b.endTryExtractSingleFromMultiValue();
            } else {
                if (lVar.isBoxed()) {
                    b.beginStoreBoxed();
                    b.emitLoadLocal(lVar.getDeclared());
                } else {
                    b.beginStoreLocal(lVar.getDeclared());
                }
            }
        }

        private void endStoreLuaLocal(LocalVariableAccessor accessor) {
            if (accessor.getVariable().isBoxed()) {
                b.endStoreBoxed();
            } else {
                b.endStoreLocal();
            }
        }

        private boolean canBeMultiValue(AST node) {
            return node instanceof FunctionCallNode || node instanceof LocalAccessNode l && l.local().getVariable().name.equals("...") ||
                            node instanceof AdjustNumberOfValuesNode adjust && adjust.requested() != 1;
        }

        private static final class RootContext {
            final Stack<BlockContext> blocks = new Stack<>();

            RootContext() {

            }
        }

        private static final class BlockContext {
            final Stack<LocalVariableAccessor> toClose = new Stack<>();
        }
    }
}
