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
    console.log(JSON.stringify({ version: pdfjs.version, items, text: items.map(i => i.str).join(''), structure, structureError }));
} finally {
    await doc.destroy();
}
