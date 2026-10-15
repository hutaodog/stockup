import { parseLitematicFile, selfCheck } from "file:///F:/xiangmu/mod/web/src/server/litematic.ts";
const files: Array<[string, number, number]> = [
  ["F:\\ddddddd\\单输出12gt.litematic", 3212, 54],
  ["F:\\桌面文件2\\schematics\\仓库.litematic", 5770, 52],
  ["F:\\桌面文件2\\schematics\\320刷铁鸡.litematic", 32156, 21],
  ["F:\\ddddddd\\推爆全树种\\推爆全树种最终版.litematic", 5598, 57],
  ["F:\\桌面文件2\\schematics\\80W猪人塔收集.litematic", 5435, 72],
  ["F:\\桌面文件2\\schematics\\130w交易所主世界端.litematic", 6235, 62],
  ["F:\\电影\\新年建筑群\\新年建筑群.litematic", 159319, 143],
];
let bad = 0;
for (const [f, t, k] of files) {
  try {
    const r: any = await (parseLitematicFile as any)(f);
    const c: any = selfCheck(r);
    const ok = r.countedBlocks === t && r.kinds === k && c.ok;
    if (!ok) bad++;
    console.log(`${ok ? "PASS" : "FAIL"}  ${f.split("\\").pop()}  counted=${r.countedBlocks}/${t} kinds=${r.kinds}/${k} outOfRange=${r.outOfRange} ${r.parseMs}ms selfCheck=${c.ok ? "ok" : c.errors.join(";")}`);
  } catch (e: any) { bad++; console.log(`ERROR ${f}: ${e.message}`); }
}
console.log(bad === 0 ? "\n全部通过（含 3 个书里没出现的投影）" : `\n${bad} 个失败`);
