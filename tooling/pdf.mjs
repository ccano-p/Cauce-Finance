import {WorkerMessageHandler} from 'pdfjs-dist/legacy/build/pdf.worker.mjs'
import {getDocument} from 'pdfjs-dist/legacy/build/pdf.mjs'
window.pdfjsWorker={WorkerMessageHandler}
window.readPDF=getDocument
