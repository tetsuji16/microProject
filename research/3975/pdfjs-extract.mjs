// Research-only local PDF.js extractor. Keep all items and logical order;
// no synthetic spaces or inverse bidi transformations.
import { readFile } from 'node:fs/promises';
import { pathToFileURL } from 'node:url';
const [modulePath, pdfPath] = process.argv.slice(2);
const pdfjs = await import(pathToFileURL(modulePath).href);
const task = pdfjs.getDocument({ data: new Uint8Array(await readFile(pdfPath)),
    useSystemFonts: false, disableFontFace: true, isEvalSupported: false });
const doc = await task.promise;
try {
    if (doc.numPages !== 1) throw new Error('Expected one page');
    const page = await doc.getPage(1);
    const content = await page.getTextContent({ disableNormalization: true });
    const items = content.items.filter(i => typeof i.str === 'string')
        .map(i => ({ str: i.str, dir: i.dir, hasEOL: i.hasEOL, transform: i.transform, width: i.width }));
    let structure = null, structureError = null;
    try { structure = await page.getStructTree(); } catch (error) { structureError = String(error); }
    let markedStructureText = null, markedStructureError = null, markedItems = null, logicalIds = null;
    if (structure) {
        try {
            const taggedContent = await page.getTextContent({ disableNormalization: true, includeMarkedContent: true });
            const byId = new Map(), stack = [];
            for (const item of taggedContent.items) {
                if (item.type === 'beginMarkedContent' || item.type === 'beginMarkedContentProps') {
                    stack.push(item.id ?? null);
                    if (item.id != null) {
                        if (byId.has(item.id)) throw new Error('Duplicate marked content ID ' + item.id);
                        byId.set(item.id, '');
                    }
                } else if (item.type === 'endMarkedContent') {
                    if (!stack.length) throw new Error('Unbalanced marked content');
                    stack.pop();
                } else if (typeof item.str === 'string') {
                    const id = stack.findLast(v => v != null);
                    if (id == null && item.str !== '') throw new Error('Untagged text');
                    if (id != null) byId.set(id, byId.get(id) + item.str);
                }
            }
            if (stack.length) throw new Error('Unclosed marked content');
            logicalIds = [];
            function walk(node) {
                if (node?.type === 'content') logicalIds.push(node.id);
                for (const child of node?.children ?? []) walk(child);
            }
            walk(structure);
            if (new Set(logicalIds).size !== logicalIds.length || logicalIds.length !== byId.size ||
                logicalIds.some(id => !byId.has(id))) throw new Error('Structure/marked content coverage mismatch');
            markedItems = Object.fromEntries(byId);
            markedStructureText = logicalIds.map(id => byId.get(id)).join('');
        } catch (error) { markedStructureError = String(error); }
    }
    console.log(JSON.stringify({ version: pdfjs.version, items, text: items.map(i => i.str).join(''), structure, structureError,
        markedStructureText, markedStructureError, markedItems, logicalIds }));
} finally {
    await doc.destroy();
}
