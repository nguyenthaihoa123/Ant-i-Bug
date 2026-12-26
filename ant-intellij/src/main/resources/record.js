() => {
  // Never read text, form values, cookies, arbitrary IDs or arbitrary attribute strings into records.
  const tags = ['main','section','article','div','form','header','footer','nav','li','ul',
    'table','tbody','tr','td','label','button','input','textarea','a'];
  const keys = ['save','submit','cancel','search','next','back','form','panel','primary','secondary','greet'];
  const records = [];
  function unique(path) {
    const nodes = document.evaluate(path, document, null, XPathResult.ORDERED_NODE_SNAPSHOT_TYPE, null);
    return nodes.snapshotLength === 1 ? nodes.snapshotItem(0) : null;
  }
  function hints(el) {
    const result = [];
    for (const attr of ['data-testid','id']) {
      for (const key of keys) {
        if (el.matches('[' + attr + '="' + key + '"]')) result.push('@' + attr + '="' + key + '"');
      }
    }
    return result;
  }
  function alternatives(el) {
    let anchor = '';
    for (let scope = el.parentElement; scope && scope !== document.body; scope = scope.parentElement) {
      const tag = scope.localName;
      if (!tags.includes(tag)) continue;
      const path = '//' + tag;
      const explicit = hints(scope).map(h => path + '[' + h + ']').find(x => unique(x) === scope);
      if (explicit) {
        anchor = explicit;
        break;
      }
      if (!anchor && ['main','section','article','form','header','footer','nav'].includes(tag)
          && unique(path) === scope) anchor = path;
    }

    // Count before actionability filtering, including disabled and hidden siblings.
    const base = (anchor ? anchor + '[count(' + anchor + ')=1]' : '') + '//' + el.localName;
    const paths = [];
    const identity = hints(el);
    let type = '';
    if (el.localName === 'input') {
      type = el.type === 'text' ? '[not(@type) or @type="text"]' : '[@type="' + el.type + '"]';
    }
    if (identity.length) {
      const exact = base + '[' + identity.join(' and ') + ']';
      paths.push(exact + '[count(' + exact + ')=1]' + type);
    }
    // Attribute loss is safe only for a sole compatible control. Never use sibling position.
    const compatible = ['data-testid','id','name'].map(attr => {
      const known = identity.find(h => h.startsWith('@' + attr + '='));
      return '[not(@' + attr + ')' + (known ? ' or ' + known : '') + ']';
    });
    paths.push(base + '[count(' + base + ')=1]' + compatible.join('') + type);
    return paths.filter(path => unique(path) === el);
  }
  function capture(event) {
    const target = event.target.closest('button,input,textarea,a');
    if (!target || records.length >= 64 || target.closest('[contenteditable]')) return;
    const input = target.matches('input,textarea');
    if (input && !target.matches('textarea,input:not([type]),input[type=text],input[type=search],input[type=email],input[type=password],input[type=tel],input[type=number]')) return;
    if (event.type === 'click') event.preventDefault();
    if (input !== (event.type === 'focusin')) return;
    const selectors = alternatives(target);
    records.push({input, selectors});
  }
  document.addEventListener('click', capture, true);
  document.addEventListener('focusin', capture, true);
  return cancel => {
    document.removeEventListener('click', capture, true);
    document.removeEventListener('focusin', capture, true);
    if (cancel) records.length = 0;
    return records.map(({input, selectors}) => {
      const target = selectors.length && unique(selectors[0]);
      if (!target || selectors.some(path => unique(path) !== target)) return {input, selectors: []};
      return {input, selectors};
    });
  };
}
