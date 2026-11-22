'use strict';
/**
 * Écriture / lecture de classeurs Excel (.xlsx, Office Open XML) sans dépendance.
 */
const { writeZip, readZip } = require('./zip');
const { parseXml, escapeXml, elements, element, descendants, textOf } = require('./xml');

function colName(i) {
  let s = '';
  i += 1;
  while (i > 0) {
    const m = (i - 1) % 26;
    s = String.fromCharCode(65 + m) + s;
    i = Math.floor((i - 1) / 26);
  }
  return s;
}

function colIndex(letters) {
  let n = 0;
  for (const ch of letters) n = n * 26 + (ch.charCodeAt(0) - 64);
  return n - 1;
}

function safeSheetName(name, used) {
  let base = String(name || 'Feuille').replace(/[\[\]:*?/\\]/g, ' ').slice(0, 31).trim() || 'Feuille';
  let n = base;
  let k = 2;
  while (used.has(n.toLowerCase())) n = `${base.slice(0, 28)} ${k++}`;
  used.add(n.toLowerCase());
  return n;
}

function cellXml(ref, v, style) {
  const s = style ? ` s="${style}"` : '';
  if (v === null || v === undefined || v === '') return '';
  if (typeof v === 'number' && Number.isFinite(v)) return `<c r="${ref}"${s}><v>${v}</v></c>`;
  if (typeof v === 'boolean') return `<c r="${ref}"${s} t="b"><v>${v ? 1 : 0}</v></c>`;
  const str = typeof v === 'object' ? JSON.stringify(v) : String(v);
  return `<c r="${ref}"${s} t="inlineStr"><is><t xml:space="preserve">${escapeXml(str)}</t></is></c>`;
}

/**
 * sheets: [{ name, columns: [{ header, key, width }], rows: [objet] }]
 *      ou [{ name, data: [[...ligne d'en-tête], [...]] }]
 */
function writeXlsx(sheets, { title = 'Export', author = 'ArchiTASC' } = {}) {
  const used = new Set();
  const files = [];
  const sheetMeta = [];
  sheets.forEach((sh, idx) => {
    const name = safeSheetName(sh.name, used);
    let matrix;
    let widths;
    if (sh.columns) {
      matrix = [sh.columns.map((c) => c.header)];
      for (const r of sh.rows || []) matrix.push(sh.columns.map((c) => (typeof c.value === 'function' ? c.value(r) : r[c.key])));
      widths = sh.columns.map((c) => c.width || Math.min(60, Math.max(10, String(c.header).length + 4)));
    } else {
      matrix = sh.data || [[]];
      widths = (matrix[0] || []).map((h) => Math.min(50, Math.max(12, String(h ?? '').length + 4)));
    }
    const nCols = Math.max(1, ...matrix.map((r) => r.length));
    const rowsXml = matrix
      .map((r, ri) => {
        const cells = r.map((v, ci) => cellXml(`${colName(ci)}${ri + 1}`, v, ri === 0 ? 1 : 2)).join('');
        return `<row r="${ri + 1}">${cells}</row>`;
      })
      .join('');
    const lastRef = `${colName(nCols - 1)}${Math.max(1, matrix.length)}`;
    const cols = widths.map((w, i) => `<col min="${i + 1}" max="${i + 1}" width="${w}" customWidth="1"/>`).join('');
    const xml =
      '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
      '<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">' +
      `<dimension ref="A1:${lastRef}"/>` +
      '<sheetViews><sheetView workbookViewId="0"' + (idx === 0 ? ' tabSelected="1"' : '') + '><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>' +
      '<sheetFormatPr defaultRowHeight="15"/>' +
      (cols ? `<cols>${cols}</cols>` : '') +
      `<sheetData>${rowsXml}</sheetData>` +
      (matrix.length > 1 ? `<autoFilter ref="A1:${lastRef}"/>` : '') +
      '</worksheet>';
    files.push({ name: `xl/worksheets/sheet${idx + 1}.xml`, data: xml });
    sheetMeta.push({ name, idx: idx + 1, ref: `A1:${lastRef}`, filter: matrix.length > 1 });
  });

  const workbook =
    '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
    '<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">' +
    '<bookViews><workbookView/></bookViews><sheets>' +
    sheetMeta.map((s) => `<sheet name="${escapeXml(s.name)}" sheetId="${s.idx}" r:id="rId${s.idx}"/>`).join('') +
    '</sheets>' +
    (sheetMeta.some((s) => s.filter)
      ? '<definedNames>' +
        sheetMeta
          .filter((s) => s.filter)
          .map((s) => {
            const [a, b] = s.ref.split(':');
            const abs = (r) => r.replace(/^([A-Z]+)(\d+)$/, '$$$1$$$2');
            return `<definedName name="_xlnm._FilterDatabase" localSheetId="${s.idx - 1}" hidden="1">'${escapeXml(s.name.replace(/'/g, "''"))}'!${abs(a)}:${abs(b)}</definedName>`;
          })
          .join('') +
        '</definedNames>'
      : '') +
    '</workbook>';

  const wbRels =
    '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
    '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">' +
    sheetMeta.map((s) => `<Relationship Id="rId${s.idx}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${s.idx}.xml"/>`).join('') +
    `<Relationship Id="rId${sheetMeta.length + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>` +
    '</Relationships>';

  const styles =
    '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
    '<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">' +
    '<fonts count="2"><font><sz val="10"/><name val="Arial"/></font><font><b/><sz val="10"/><color rgb="FFFFFFFF"/><name val="Arial"/></font></fonts>' +
    '<fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill>' +
    '<fill><patternFill patternType="solid"><fgColor rgb="FF4F5468"/><bgColor indexed="64"/></patternFill></fill></fills>' +
    '<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>' +
    '<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>' +
    '<cellXfs count="3"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>' +
    '<xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center" wrapText="1"/></xf>' +
    '<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1"><alignment vertical="top" wrapText="1"/></xf></cellXfs>' +
    '<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>' +
    '</styleSheet>';

  const now = new Date().toISOString().replace(/\.\d+Z$/, 'Z');
  const core =
    '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
    '<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:dcterms="http://purl.org/dc/terms/" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">' +
    `<dc:title>${escapeXml(title)}</dc:title><dc:creator>${escapeXml(author)}</dc:creator>` +
    `<dcterms:created xsi:type="dcterms:W3CDTF">${now}</dcterms:created><dcterms:modified xsi:type="dcterms:W3CDTF">${now}</dcterms:modified>` +
    '</cp:coreProperties>';

  const contentTypes =
    '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
    '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">' +
    '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>' +
    '<Default Extension="xml" ContentType="application/xml"/>' +
    '<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>' +
    sheetMeta.map((s) => `<Override PartName="/xl/worksheets/sheet${s.idx}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>`).join('') +
    '<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>' +
    '<Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>' +
    '</Types>';

  const rootRels =
    '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
    '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">' +
    '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>' +
    '<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>' +
    '</Relationships>';

  return writeZip([
    { name: '[Content_Types].xml', data: contentTypes },
    { name: '_rels/.rels', data: rootRels },
    { name: 'docProps/core.xml', data: core },
    { name: 'xl/workbook.xml', data: workbook },
    { name: 'xl/_rels/workbook.xml.rels', data: wbRels },
    { name: 'xl/styles.xml', data: styles },
    ...files,
  ]);
}

/** Buffer .xlsx → [{ name, rows: [[valeurs]] }] */
function readXlsx(buf) {
  const files = readZip(buf);
  const get = (n) => {
    const b = files.get(n) || files.get(n.replace(/^\//, ''));
    return b ? b.toString('utf8') : null;
  };
  const wbXml = get('xl/workbook.xml');
  if (!wbXml) throw new Error("Le fichier n'est pas un classeur Excel (.xlsx) valide.");
  const wb = parseXml(wbXml);
  const relsXml = get('xl/_rels/workbook.xml.rels');
  const rels = {};
  if (relsXml) for (const r of elements(parseXml(relsXml), 'Relationship')) rels[r.attrs.Id] = r.attrs.Target;
  const sst = [];
  const sstXml = get('xl/sharedStrings.xml');
  if (sstXml) for (const si of elements(parseXml(sstXml), 'si')) sst.push(descendants(si, 't').map(textOf).join(''));
  const sheets = [];
  for (const s of descendants(wb, 'sheet')) {
    const rid = s.attrs['r:id'] || Object.entries(s.attrs).find(([k]) => k.endsWith(':id'))?.[1];
    let target = rels[rid] || '';
    target = target.startsWith('/') ? target.slice(1) : 'xl/' + target.replace(/^\.\//, '');
    const xml = get(target);
    if (!xml) continue;
    const doc = parseXml(xml);
    const rows = [];
    for (const row of descendants(doc, 'row')) {
      const rIdx = parseInt(row.attrs.r, 10) - 1;
      const arr = [];
      let ci = 0;
      for (const c of elements(row, 'c')) {
        const ref = c.attrs.r;
        if (ref) ci = colIndex(ref.replace(/\d+/g, ''));
        const t = c.attrs.t;
        let v;
        if (t === 'inlineStr') v = descendants(c, 't').map(textOf).join('');
        else {
          const vEl = element(c, 'v');
          const raw = vEl ? textOf(vEl) : '';
          if (t === 's') v = sst[parseInt(raw, 10)] ?? '';
          else if (t === 'b') v = raw === '1';
          else if (t === 'str' || t === 'e') v = raw;
          else v = raw === '' ? '' : Number.isNaN(Number(raw)) ? raw : Number(raw);
        }
        arr[ci] = v;
        ci++;
      }
      rows[Number.isFinite(rIdx) ? rIdx : rows.length] = arr;
    }
    sheets.push({ name: s.attrs.name, rows: Array.from(rows, (r) => r || []) });
  }
  return sheets;
}

/** Feuille → objets en utilisant la première ligne comme en-tête. */
function sheetToObjects(sheet) {
  const [header = [], ...rest] = sheet.rows;
  const keys = header.map((h) => String(h ?? '').trim());
  return rest
    .map((r, i) => {
      const o = { __ligne: i + 2 };
      keys.forEach((k, ci) => { if (k) o[k] = r[ci] === undefined ? '' : r[ci]; });
      return o;
    })
    .filter((o) => keys.some((k) => k && o[k] !== '' && o[k] !== undefined));
}

/** Numéro de série Excel → AAAA-MM-JJ */
function excelDate(v) {
  if (typeof v === 'number' && v > 20000 && v < 80000) {
    const d = new Date(Math.round((v - 25569) * 86400000));
    return d.toISOString().slice(0, 10);
  }
  if (typeof v === 'string') {
    const m = /^(\d{2})\/(\d{2})\/(\d{4})$/.exec(v.trim());
    if (m) return `${m[3]}-${m[2]}-${m[1]}`;
  }
  return v === undefined || v === null ? '' : String(v).trim();
}

module.exports = { writeXlsx, readXlsx, sheetToObjects, excelDate, colName };
