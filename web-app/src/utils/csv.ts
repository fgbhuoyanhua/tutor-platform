/**
 * CSV 单元格转义：
 * 1) 先做公式注入中和：以 =、+、-、@（含前面带空白）或制表符/回车开头的字符串，
 *    在前加英文单引号，让 Excel 按文本显示；
 * 2) 再做原有引号转义：包含逗号、引号、换行时用双引号包裹并转义内部引号。
 */
export function csvCell(v: unknown): string {
  const raw = v == null ? '' : String(v);
  if (raw === '') return '';
  const safe = /^(?:\s*[=+\-@]|[\t\r])/.test(raw) ? `'${raw}` : raw;
  return /[",\n\r]/.test(safe) ? `"${safe.replace(/"/g, '""')}"` : safe;
}

/** 生成带 UTF-8 BOM 的 CSV 并触发浏览器下载（Excel 打开中文不乱码） */
export function downloadCsv(filename: string, lines: string[]): void {
  const blob = new Blob(['\uFEFF' + lines.join('\r\n')], { type: 'text/csv;charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}
