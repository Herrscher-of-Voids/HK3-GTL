const $ = selector => document.querySelector(selector);
const all = selector => [...document.querySelectorAll(selector)];
const topics = all('.topic'), records = all('.record'), tiers = all('.tier');
const query = $('#tquery'), recordQuery = $('#fquery'), stage = $('#stage');
const canonical = text => text.toLowerCase().replace(/\s+/g, '');
for (const el of [...topics, ...records]) {
  el.searchText = canonical(`${el.id} ${el.dataset.key} ${el.textContent}`);
  el.searchTitle = canonical(el.dataset.title);
}
function matches(entries, input, level = '') {
  const text = canonical(input.value);
  const pool = entries.filter(el => !level || level === el.dataset.stage);
  const exact = pool.find(el => el.searchTitle === text || canonical(el.id.replace(/^fact-/, '')) === text);
  const found = exact ? [exact] : pool.filter(el => el.searchText.includes(text));
  const visible = new Set(found);
  for (const el of entries) el.hidden = !visible.has(el);
  return found;
}
function count(id, found) {
  $(id).textContent = found.length ? `${found.length} 项` : '没有匹配项；请换一个关键词。';
}
function filter() {
  const found = matches(topics, query, stage.value);
  for (const el of tiers) el.hidden = !el.querySelector('.topic:not([hidden])');
  count('#tcount', found);
  count('#fcount', matches(records, recordQuery));
  return found;
}
function reveal() {
  const el = document.getElementById(location.hash.slice(1));
  if (!el?.matches('.entry')) return;
  if (el.hidden) {
    if (el.classList.contains('topic')) {
      query.value = '';
      stage.value = '';
    } else recordQuery.value = '';
    filter();
  }
  el.open = true;
  requestAnimationFrame(() => el.scrollIntoView({block: 'start'}));
}
for (const el of [query, recordQuery, stage]) el.addEventListener('input', filter);
$('#quick-search').addEventListener('submit', event => {
  event.preventDefault();
  query.value = $('#qhead').value;
  stage.value = '';
  const found = filter();
  const destination = found.length === 1 ? found[0].id : 'lookup';
  if (location.hash === `#${destination}`) {
    if (found.length === 1) reveal();
    else $('#lookup').scrollIntoView({block: 'start'});
  } else location.hash = destination;
});
addEventListener('hashchange', reveal);
document.addEventListener('click', event => {
  const link = event.target.closest('a[href^="#"]');
  if (link && link.hash === location.hash) reveal();
});
filter();
reveal();
