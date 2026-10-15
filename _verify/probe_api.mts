import * as M from "file:///F:/xiangmu/mod/web/src/server/litematic.ts";
console.log("导出成员:", Object.keys(M).join(", "));
const r: any = M.parseLitematicFile("F:\\ddddddd\\单输出12gt.litematic");
console.log("返回值字段:", Object.keys(r).join(", "));
console.log("countedBlocks=", r.countedBlocks, " kinds=", r.kinds, " materials? ", Array.isArray(r.materials), " 材料条数=", r.materials?.length);
try {
  const c: any = (M as any).selfCheck(r);
  console.log("selfCheck 返回:", JSON.stringify(c));
} catch (e: any) {
  console.log("selfCheck 抛错:", e.message);
}
