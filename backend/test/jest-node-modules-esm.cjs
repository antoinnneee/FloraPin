'use strict';

const crypto = require('node:crypto');
const ts = require('typescript');

/**
 * Transforme les modules ESM de `node_modules` (notamment NestJS 12) en
 * CommonJS pour Jest 30 sous Node 22, qui n'active pas encore `require(esm)`
 * dans le runtime VM de Jest (supporté nativement à partir de Node 24.9).
 *
 * `typescript.transpileModule` laisse `import.meta.url` intact en sortie CJS,
 * et les fichiers ESM qui déclarent `const require = createRequire(import.meta.url)`
 * entrent en collision avec le paramètre `require` injecté par CommonJS.
 * Le transformer AST :
 * 1. supprime les `const require = createRequire(import.meta.url)` au niveau module ;
 * 2. remplace les autres expressions `import.meta.url` par `pathToFileURL(__filename).href`.
 */
function isRequireFromCreateRequire(node) {
  if (!ts.isVariableStatement(node)) return false;
  const declarations = node.declarationList.declarations;
  if (declarations.length !== 1) return false;
  const decl = declarations[0];
  if (!ts.isIdentifier(decl.name) || decl.name.text !== 'require') return false;
  const init = decl.initializer;
  if (!init || !ts.isCallExpression(init)) return false;
  return (
    ts.isIdentifier(init.expression) &&
    init.expression.text === 'createRequire'
  );
}

function adaptEsmToCjs(context) {
  const { factory } = context;

  const visit = (node) => {
    if (isRequireFromCreateRequire(node)) {
      return undefined;
    }
    if (
      ts.isPropertyAccessExpression(node) &&
      node.name.text === 'url' &&
      ts.isMetaProperty(node.expression) &&
      node.expression.keywordToken === ts.SyntaxKind.ImportKeyword &&
      node.expression.name.text === 'meta'
    ) {
      return factory.createPropertyAccessExpression(
        factory.createCallExpression(
          factory.createPropertyAccessExpression(
            factory.createCallExpression(
              factory.createIdentifier('require'),
              undefined,
              [factory.createStringLiteral('node:url')],
            ),
            factory.createIdentifier('pathToFileURL'),
          ),
          undefined,
          [factory.createIdentifier('__filename')],
        ),
        factory.createIdentifier('href'),
      );
    }
    return ts.visitEachChild(node, visit, context);
  };

  return (sourceFile) => ts.visitNode(sourceFile, visit);
}

module.exports = {
  getCacheKey(sourceText, sourcePath, options) {
    return crypto
      .createHash('sha256')
      .update('jest-node-modules-esm:v2')
      .update('\0')
      .update(sourcePath)
      .update('\0')
      .update(sourceText)
      .update('\0')
      .update(options.configString || '')
      .digest('hex');
  },
  process(sourceText, sourcePath) {
    const result = ts.transpileModule(sourceText, {
      fileName: sourcePath,
      compilerOptions: {
        module: ts.ModuleKind.CommonJS,
        target: ts.ScriptTarget.ES2021,
        esModuleInterop: true,
        allowJs: true,
        sourceMap: false,
      },
      transformers: {
        before: [adaptEsmToCjs],
      },
    });
    return { code: result.outputText };
  },
};
