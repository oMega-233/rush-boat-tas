"""Compile a small read-only Python expression language for TAS routes."""

import ast


ARITHMETIC = {ast.Add: '+', ast.Sub: '-', ast.Mult: '*', ast.FloorDiv: '//', ast.Mod: '%'}
COMPARISONS = {ast.Eq: '==', ast.NotEq: '!=', ast.Lt: '<', ast.LtE: '<=', ast.Gt: '>', ast.GtE: '>='}
FUNCTIONS = {'core': (1, 1), 'built': (3, 4), 'done': (1, 1), 'step_state': (1, 1), 'tick': (0, 0)}


def compile_program(source):
    if not isinstance(source, str) or not source.strip() or len(source) > 2048:
        raise ValueError('A script needs one expression of at most 2048 characters')

    def compile_node(node):
        if isinstance(node, ast.Constant):
            if node.value is None or type(node.value) in (bool, str):
                return node.value
            if type(node.value) == int and -2147483648 <= node.value <= 2147483647:
                return node.value
        if isinstance(node, ast.BoolOp):
            op = 'and' if isinstance(node.op, ast.And) else 'or'
            return [op, *map(compile_node, node.values)]
        if isinstance(node, ast.UnaryOp) and isinstance(node.op, (ast.Not, ast.USub)):
            return ['not' if isinstance(node.op, ast.Not) else 'negate', compile_node(node.operand)]
        if isinstance(node, ast.BinOp) and type(node.op) in ARITHMETIC:
            return [ARITHMETIC[type(node.op)], compile_node(node.left), compile_node(node.right)]
        if isinstance(node, ast.Compare) and all(type(op) in COMPARISONS for op in node.ops):
            pairs = zip(node.ops, [node.left, *node.comparators[:-1]], node.comparators)
            tests = [[COMPARISONS[type(op)], compile_node(left), compile_node(right)] for op, left, right in pairs]
            return tests[0] if len(tests) == 1 else ['and', *tests]
        if isinstance(node, ast.IfExp):
            return ['if', compile_node(node.test), compile_node(node.body), compile_node(node.orelse)]
        if isinstance(node, ast.Call) and isinstance(node.func, ast.Name) and node.func.id in FUNCTIONS and not node.keywords:
            low, high = FUNCTIONS[node.func.id]
            if low <= len(node.args) <= high:
                return [node.func.id, *map(compile_node, node.args)]
        raise ValueError(f'Unsupported script expression: {type(node).__name__}')

    try:
        program = compile_node(ast.parse(source.strip(), mode='eval').body)
    except (SyntaxError, RecursionError) as error:
        raise ValueError(f'Invalid script expression: {error}') from error
    pending = [(program, 0)]
    while pending:
        node, depth = pending.pop()
        if depth > 16:
            raise ValueError('Script expression nesting exceeds 16')
        if isinstance(node, list):
            if node[0] in ('and', 'or') and len(node) > 17:
                raise ValueError('Use at most 16 terms in an and/or expression')
            pending.extend((child, depth + 1) for child in node[1:])
    return program


def compile_step(step):
    """Resolve script text into the same expression trees for TOML, JSON and MCP."""
    result = dict(step)
    for table in (result, dict(result.get('when', {})) if isinstance(result.get('when'), dict) else None):
        if table is None:
            continue
        if table is not result:
            result['when'] = table
        if 'script' in table:
            if 'program' in table:
                raise ValueError('Supply only one of script and program')
            table['program'] = compile_program(table.pop('script'))
    return result
